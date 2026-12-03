package CAPS.CAPS_GPU_Server_Manage.instance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.service.CreditStopJob;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;

/** 크레딧을 다 쓰면: 잔액은 0에서 멈추고, 크레딧 강제가 켜져 있으면 플랫폼이 그 사용자의 인스턴스를 중지한다 */
class CreditStopIntegrationTest extends IntegrationTestSupport {

	@Autowired
	private CreditStopJob job;
	@Autowired
	private InstanceRepository instanceRepository;
	@Autowired
	private InstanceService instanceService;
	@Autowired
	private CreditService creditService;
	@Autowired
	private UserService userService;
	@Autowired
	private EventService eventService;
	@Autowired
	private TransactionTemplate transactionTemplate;
	@Autowired
	private Clock clock;

	@AfterEach
	void reset() {
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE status IN ('RUNNING', 'STOPPING')");
	}

	/** 크레딧 강제가 켜진 배포의 작업. 테스트의 기본 설정은 꺼져 있다 */
	private CreditStopJob enforcing() {
		AppProperties properties = mock(AppProperties.class);
		when(properties.credit()).thenReturn(new AppProperties.Credit(true));
		return new CreditStopJob(instanceRepository, instanceService, creditService, userService, eventService, properties,
				transactionTemplate, clock);
	}

	@Test
	@DisplayName("다 쓴 사용자의 인스턴스는 CREDIT_EXHAUSTED로 중지하고 알린다. 크레딧이 남은 사용자와 요율이 0인 인스턴스는 그대로다")
	void stopsWhenCreditsRunOut() {
		Stage s = stage("cst");
		int spent = user("cstspent", "100");
		int rich = user("cstrich", "1000");
		// 요율 50으로 3시간: 150을 썼고 잔액은 100이다
		int over = running(s, spent, "over", "50", 180);
		int free = running(s, spent, "free", "0", 180);
		int fine = running(s, rich, "fine", "50", 180);

		enforcing().run();
		enforcing().run();

		assertThat(jdbcTemplate.queryForMap("SELECT status, end_reason, end_message FROM instance WHERE id = ?", over))
				.containsEntry("status", "STOPPING").containsEntry("end_reason", "CREDIT_EXHAUSTED")
				.containsEntry("end_message", "크레딧이 모두 소진되어 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 크레딧을 받으면 다시 시작할 수 있습니다.");
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'CREDIT_STOPPED' AND instance_id = ? AND user_id = ?",
				Integer.class, over, spent)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, free)).isEqualTo("RUNNING");
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, fine)).isEqualTo("RUNNING");
		// 추정 잔액은 0에서 멈춘다
		assertThat(creditService.summary((long) spent).balance()).isEqualByComparingTo("0");

		// 인스턴스가 끝나면 남은 잔액(100)까지만 차감한다. 원장의 합과 잔액은 같다
		assertThat(instanceService.transit((long) over, InstanceTransition.stopped(null, null, Instant.now())).applied()).isTrue();
		assertThat(jdbcTemplate.queryForObject("SELECT credit_balance FROM users WHERE id = ?", BigDecimal.class, spent))
				.isEqualByComparingTo("0");
		assertThat(jdbcTemplate.queryForObject("SELECT amount FROM credit_transaction WHERE type = 'USAGE' AND instance_id = ?",
				BigDecimal.class, over)).isEqualByComparingTo("-100");
		assertThat(jdbcTemplate.queryForObject("SELECT sum(amount) FROM credit_transaction WHERE user_id = ?", BigDecimal.class, spent))
				.isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("크레딧 강제가 꺼진 배포에서는 중지하지 않는다. 그래도 정산은 잔액을 0 아래로 내리지 않는다")
	void doesNotStopWhenNotEnforced() {
		Stage s = stage("cso");
		int spent = user("csospent", "10");
		int over = running(s, spent, "over", "50", 180);

		job.run();

		assertThat(jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, over)).isEqualTo("RUNNING");
		assertThat(instanceService.transit((long) over, InstanceTransition.stopped(
				CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason.KILLED, null, Instant.now())).applied()).isTrue();
		assertThat(jdbcTemplate.queryForObject("SELECT credit_balance FROM users WHERE id = ?", BigDecimal.class, spent))
				.isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("0보다 작은 잔액은 저장되지 않는다(DB 제약)")
	void databaseRefusesNegativeBalance() {
		int u = user("csneg", "5");
		org.assertj.core.api.Assertions.assertThatThrownBy(
				() -> jdbcTemplate.update("UPDATE users SET credit_balance = -0.01 WHERE id = ?", u))
				.isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
	}

	private record Stage(int gpu, int tier, int image) {
	}

	private Stage stage(String key) {
		int node = insertNode(key, "ACTIVE", null, 8);
		int model = insertGpuModel("CST card " + key, 12288, 200, 64);
		int gpu = insertGpu(node, model, 0, 12000);
		int tier = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour) VALUES (?, 2048, 20, 50) RETURNING id",
				Integer.class, key + ".small");
		int image = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES (?, 'RUNTIME', 'r.example/cst:1') RETURNING id",
				Integer.class, "cst " + key);
		return new Stage(gpu, tier, image);
	}

	/** 잔액이 있는 연구자. 원장에도 같은 금액의 부여를 남겨 원장의 합이 잔액과 같게 한다 */
	private int user(String studentNo, String balance) {
		insertUser(studentNo, "RESEARCHER", "ACTIVE", false);
		int id = userId(studentNo);
		jdbcTemplate.update("UPDATE users SET credit_balance = ?::numeric WHERE id = ?", balance, id);
		jdbcTemplate.update("INSERT INTO credit_transaction (user_id, type, amount, balance_after) VALUES (?, 'GRANT', ?::numeric, ?::numeric)",
				id, balance, balance);
		return id;
	}

	private int running(Stage s, int user, String name, String rate, int minutesAgo) {
		String studentNo = jdbcTemplate.queryForObject("SELECT student_no FROM users WHERE id = ?", String.class, user);
		return jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
				+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', 2048, 2248, "
				+ "?::numeric, 20, 'r.example/cst:1', now() - make_interval(mins => ?)) RETURNING id", Integer.class, user, s.tier(), s.image(),
				s.gpu(), name, studentNo + "-" + name, rate, minutesAgo);
	}
}
