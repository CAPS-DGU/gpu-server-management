package CAPS.CAPS_GPU_Server_Manage.privilege;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.privilege.service.AllowanceService;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import jakarta.persistence.EntityManager;

/**
 * 혜택: 명단으로 사람을 더하고, 매주 크레딧을 준다. 사용분은 남은 혜택에서 먼저 나가고, 여럿이면 가장 큰 것 하나,
 * 끝난 혜택은 세지 않고, 지난주에 쓴 양은 이번 주에 영향을 주지 않는다.
 */
class PrivilegeIntegrationTest extends IntegrationTestSupport {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	@Autowired
	private CreditService creditService;

	@Autowired
	private InstanceRepository instanceRepository;

	@Autowired
	private EntityManager entityManager;

	@Test
	@DisplayName("관리자가 혜택을 만들고 명단으로 사람을 더하면 그 사람은 매주 크레딧을 받고, 목록에 받는 사람 수가 보이며, 삭제할 수 있다")
	void createGrantAndDelete() throws Exception {
		String admin = admin("privadm1");
		insertUser("privstu1", "STUDENT", "ACTIVE", false);
		insertUser("privstu2", "STUDENT", "DORMANT", false);
		String created = mockMvc.perform(json(post("/api/v1/admin/privileges"),
				Map.of("name", "2027-1 머신러닝 실습", "weeklyCredits", 100, "note", "김 교수님 요청"))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		int id = JsonPath.read(created, "$.id");

		Map<String, Object> batch = Map.of("operation", "PRIVILEGE", "label", "2027-1 머신러닝 실습", "privilegeId", id,
				"rows", List.of(row("privstu1"), row("privstu2"), row("nobody77")));
		mockMvc.perform(json(post("/api/v1/admin/account-batches/preview"), batch).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$.rows[0].outcome").value("PRIVILEGED"))
				.andExpect(jsonPath("$.rows[1].outcome").value("NOT_ACTIVE"))
				.andExpect(jsonPath("$.rows[2].outcome").value("UNKNOWN"));
		mockMvc.perform(json(post("/api/v1/admin/account-batches"), batch).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.applied").value(1)).andExpect(jsonPath("$.privilegeId").value(id));
		// 다시 올리면 이미 받는 사람이다
		mockMvc.perform(json(post("/api/v1/admin/account-batches/preview"), batch).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$.rows[0].outcome").value("ALREADY"));

		mockMvc.perform(get("/api/v1/admin/privileges").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$[?(@.id == " + id + ")].members").value(org.hamcrest.Matchers.contains(1)));
		String student = accessToken(login("privstu1", PASSWORD));
		mockMvc.perform(get("/api/v1/users/me/credits").header(HttpHeaders.AUTHORIZATION, bearer(student)))
				.andExpect(jsonPath("$.weeklyAllowance").value(100.0))
				.andExpect(jsonPath("$.allowanceLeft").value(100.0))
				.andExpect(jsonPath("$.privileges[0]").value("2027-1 머신러닝 실습"));

		mockMvc.perform(delete("/api/v1/admin/privileges/" + id).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/v1/users/me/credits").header(HttpHeaders.AUTHORIZATION, bearer(student)))
				.andExpect(jsonPath("$.weeklyAllowance").value(0.0));
	}

	@Test
	@Transactional
	@DisplayName("사용분은 이번 주 혜택에서 먼저 나가고 모자란 만큼 잔액에서 나간다. 혜택이 둘이면 큰 것, 끝난 혜택과 지난달 사용은 세지 않는다")
	void allowanceIsSpentFirst() {
		insertUser("privuse", "RESEARCHER", "ACTIVE", false);
		long user = userId("privuse");
		jdbcTemplate.update("UPDATE users SET credit_balance = 50 WHERE id = ?", user);
		privilege("작은 혜택", 40, null, user);
		privilege("큰 혜택", 100, null, user);
		privilege("끝난 혜택", 500, LocalDate.now(SEOUL).minusDays(1), user);
		// 지난주에 혜택에서 쓴 양은 이번 주에 영향을 주지 않는다: 100을 혜택으로 쓰고 그 항목을 지난달로 옮긴다
		settle(user, 100);
		jdbcTemplate.update("UPDATE credit_transaction SET created_at = ? WHERE user_id = ?",
				Timestamp.from(AllowanceService.weekStart(LocalDate.now(SEOUL)).atStartOfDay(SEOUL).toInstant().minusSeconds(60)), user);

		settle(user, 30); // 혜택 100 중 30
		assertThat(balance(user)).isEqualByComparingTo("50.00");
		settle(user, 80); // 혜택 70 + 잔액 10
		assertThat(balance(user)).isEqualByComparingTo("40.00");
		assertThat(jdbcTemplate.queryForObject("SELECT allowance_amount FROM credit_transaction WHERE user_id = ? ORDER BY id DESC LIMIT 1",
				BigDecimal.class, user)).isEqualByComparingTo("-70.00");
		assertThat(creditService.summary(user).allowanceLeft()).isEqualByComparingTo("0.00");
		assertThat(creditService.summary(user).weeklyAllowance()).isEqualByComparingTo("100.00");
	}

	private void privilege(String name, int weekly, LocalDate endsOn, long userId) {
		int id = jdbcTemplate.queryForObject("INSERT INTO privilege (name, weekly_credits, ends_on) VALUES (?, ?, ?) RETURNING id",
				Integer.class, name, weekly, endsOn == null ? null : java.sql.Date.valueOf(endsOn));
		jdbcTemplate.update("INSERT INTO privilege_member (privilege_id, user_id) VALUES (?, ?)", id, userId);
	}

	/** credits만큼 쓴(요율 1, credits시간) 끝난 인스턴스를 정산한다 */
	private void settle(long userId, int credits) {
		int tier = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour) VALUES (?, 1024, 10, 1) RETURNING id",
				Integer.class, "priv." + System.nanoTime());
		int image = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES (?, 'RUNTIME', 'r.example/p:1') RETURNING id",
				Integer.class, "혜택 시험 " + System.nanoTime());
		Instant end = Instant.now();
		int id = jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, usable_mib, "
				+ "credit_per_hour, disk_quota_gb, image_reference, started_at, ended_at) VALUES (?, ?, ?, ?, 'STOPPED', 1024, 1, 10, "
				+ "'r.example/p:1', ?, ?) RETURNING id", Integer.class, userId, tier, image, "privuse-" + System.nanoTime() % 100000,
				Timestamp.from(end.minusSeconds(3600L * credits)), Timestamp.from(end));
		creditService.settle(instanceRepository.findById((long) id).orElseThrow());
		entityManager.flush();
	}

	private BigDecimal balance(long userId) {
		entityManager.flush();
		return jdbcTemplate.queryForObject("SELECT credit_balance FROM users WHERE id = ?", BigDecimal.class, userId);
	}

	private String admin(String studentNo) throws Exception {
		insertUser(studentNo, "ADMIN", "ACTIVE", false);
		return accessToken(login(studentNo, PASSWORD));
	}

	private static Map<String, Object> row(String studentNo) {
		Map<String, Object> m = new HashMap<>();
		m.put("studentNo", studentNo);
		return m;
	}
}
