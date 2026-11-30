package CAPS.CAPS_GPU_Server_Manage.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.credit.repository.CreditTransactionRepository;
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition.Placement;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuRepository;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;

/**
 * 크레딧 API(부여, 조정, 내역, 내 크레딧)와 사용분 정산을 실제 PostgreSQL에서 확인한다.
 * Runner가 아직 없어, 인스턴스의 배치, 실행, 종료 보고는 테스트에서 상태 전이(InstanceService.transit)를 직접 호출해 대신한다.
 * 테이블은 여러 테스트가 함께 사용하므로, 테스트마다 자기가 만든 계정과 인스턴스의 id로만 확인한다.
 * 정산의 숫자는 요율 50으로 3시간 21분 7초에 167.60인 예를 따른다.
 */
class CreditIntegrationTest extends IntegrationTestSupport {

	private static final String GRANTS = "/api/v1/admin/credits/grants";
	private static final String ADMIN_TRANSACTIONS = "/api/v1/admin/credits/transactions";
	private static final String MY_CREDITS = "/api/v1/users/me/credits";
	private static final String MY_TRANSACTIONS = MY_CREDITS + "/transactions";
	private static final String INSTANCES = "/api/v1/instances";

	/** 3시간 21분 7초 */
	private static final long RUN_SECONDS = 3 * 3600 + 21 * 60 + 7;

	@Autowired
	private CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService outageService;

	@Autowired
	private CAPS.CAPS_GPU_Server_Manage.privilege.service.AllowanceService allowanceService;

	@Autowired
	private InstanceService instanceService;

	@Autowired
	private CreditService creditService;

	@Autowired
	private CreditTransactionRepository creditTransactionRepository;

	@Autowired
	private UserService userService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private GpuRepository gpuRepository;

	@Autowired
	private Clock clock;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Test
	@DisplayName("여러 명에게 부여하거나 조정할 때 한 명이라도 검증에 실패하면 아무에게도 적용되지 않는다")
	void grantToManyIsAllOrNothing() throws Exception {
		insertUser("credadmin1", "ADMIN", "ACTIVE", false);
		insertUser("credrich", "RESEARCHER", "ACTIVE", false);
		insertUser("credpoor", "RESEARCHER", "ACTIVE", false);
		insertUser("credpending", "STUDENT", "PENDING", false);
		String admin = accessToken(login("credadmin1", PASSWORD));
		String richToken = accessToken(login("credrich", PASSWORD));
		int rich = userId("credrich");
		int poor = userId("credpoor");
		int pending = userId("credpending");

		// 부여: 두 명에게 500씩. 같은 사용자를 두 번 지정해도 한 번만 적용된다
		grant(admin, List.of(rich, poor, rich), "GRANT", "500.00", "2026-2학기 연구 배정")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.count").value(2))
				.andExpect(content().string(containsString("\"totalAmount\":1000.00")));
		grant(admin, List.of(rich), "GRANT", "1000", null).andExpect(status().isCreated());
		assertThat(balance(rich)).isEqualTo("1500.00");
		assertThat(balance(poor)).isEqualTo("500.00");

		// 600을 차감하는 조정: 한 명은 가능하지만 다른 한 명의 잔액이 0 아래로 내려가므로 둘 다 그대로다
		grant(admin, List.of(rich, poor), "ADJUST", "-600", "잘못 준 것 회수")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
		// 없는 사용자나 승인 대기 계정이 섞여 있어도 아무에게도 적용되지 않는다
		grant(admin, List.of(rich, 999999), "GRANT", "10", null).andExpect(status().isNotFound());
		grant(admin, List.of(rich, pending), "GRANT", "10", null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		assertThat(balance(rich)).isEqualTo("1500.00");
		assertThat(balance(poor)).isEqualTo("500.00");
		assertThat(lines(rich)).isEqualTo(2);
		assertThat(lines(poor)).isEqualTo(1);
		assertThat(lines(pending)).isZero();

		// 금액과 종류의 규칙: 0은 허용하지 않고, 부여는 양수만, 조정에는 사유가 있어야 한다
		grant(admin, List.of(rich), "GRANT", "0", null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
		grant(admin, List.of(rich), "GRANT", "-10", null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
		grant(admin, List.of(rich), "ADJUST", "-10", "  ")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		grant(admin, List.of(rich), "USAGE", "-10", "사용분").andExpect(status().isBadRequest());
		// 입력 제한: 소수 둘째 자리까지, 절댓값 1,000,000까지, 대상은 한 명 이상
		grant(admin, List.of(rich), "GRANT", "10.005", null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
		grant(admin, List.of(rich), "GRANT", "1000000.01", null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
		grant(admin, List.of(), "GRANT", "10", null)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("userIds"));
		grant(richToken, List.of(rich), "GRANT", "10", null).andExpect(status().isForbidden());
		assertThat(balance(rich)).isEqualTo("1500.00");

		// 잔액이 0이 되는 금액까지는 차감할 수 있다
		grant(admin, List.of(rich, poor), "ADJUST", "-500", " 잘못 준 것 회수 ")
				.andExpect(status().isCreated())
				.andExpect(content().string(containsString("\"totalAmount\":-1000.00")));
		assertThat(balance(rich)).isEqualTo("1000.00");
		assertThat(balance(poor)).isEqualTo("0.00");

		// 내 내역: 최신순이고 항목마다 기록 직후의 잔액이 있다
		call(richToken, get(MY_TRANSACTIONS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].type").value(contains("ADJUST", "GRANT", "GRANT")))
				.andExpect(jsonPath("$.content[*].amount").value(contains(-500.0, 1000.0, 500.0)))
				.andExpect(jsonPath("$.content[*].balanceAfter").value(contains(1000.0, 1500.0, 500.0)))
				.andExpect(jsonPath("$.content[0].memo").value("잘못 준 것 회수"))
				.andExpect(jsonPath("$.content[0].instance").value((Object) null))
				.andExpect(jsonPath("$.content[1].memo").value((Object) null))
				.andExpect(jsonPath("$.content[0].createdBy").doesNotExist())
				.andExpect(content().string(containsString("\"amount\":-500.00")))
				.andExpect(jsonPath("$.totalElements").value(3));
		call(richToken, get(MY_TRANSACTIONS).param("size", "2").param("page", "1"))
				.andExpect(jsonPath("$.content[*].amount").value(contains(500.0)))
				.andExpect(jsonPath("$.totalPages").value(2));
		call(richToken, get(MY_CREDITS))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("\"balance\":1000.00")))
				.andExpect(content().string(containsString("\"settledBalance\":1000.00")))
				.andExpect(content().string(containsString("\"burnRatePerHour\":0.00")))
				.andExpect(jsonPath("$.hoursLeft").value((Object) null))
				.andExpect(jsonPath("$.enforced").value(false));

		// 관리자의 내역: 검색어(학번, 이름), 사용자, 종류, 기간으로 필터링한다. 누구의 잔액이 바뀌었는지와 누가 처리했는지를 함께 포함한다
		call(admin, get(ADMIN_TRANSACTIONS).param("q", "CREDPOOR"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].type").value(contains("ADJUST", "GRANT")))
				.andExpect(jsonPath("$.content[0].user.id").value(poor))
				.andExpect(jsonPath("$.content[0].user.studentNo").value("credpoor"))
				.andExpect(jsonPath("$.content[0].user.name").value("시험 계정"))
				.andExpect(jsonPath("$.content[0].createdBy.studentNo").value("credadmin1"))
				.andExpect(jsonPath("$.content[0].instance").value((Object) null))
				.andExpect(jsonPath("$.totalElements").value(2));
		call(admin, get(ADMIN_TRANSACTIONS).param("userId", String.valueOf(rich)).param("type", "GRANT"))
				.andExpect(jsonPath("$.content[*].amount").value(contains(1000.0, 500.0)));
		String soon = Instant.now().plusSeconds(60).toString();
		String longAgo = Instant.now().minusSeconds(3600).toString();
		call(admin, get(ADMIN_TRANSACTIONS).param("userId", String.valueOf(rich)).param("from", longAgo).param("to", soon))
				.andExpect(jsonPath("$.totalElements").value(3));
		call(admin, get(ADMIN_TRANSACTIONS).param("userId", String.valueOf(rich)).param("from", soon))
				.andExpect(jsonPath("$.totalElements").value(0));
		call(admin, get(ADMIN_TRANSACTIONS).param("userId", String.valueOf(rich)).param("to", longAgo))
				.andExpect(jsonPath("$.totalElements").value(0));
		call(admin, get(ADMIN_TRANSACTIONS).param("from", "yesterday")).andExpect(status().isBadRequest());
		call(richToken, get(ADMIN_TRANSACTIONS)).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("같은 사용자에게 부여하는 요청이 동시에 들어와도 하나도 사라지지 않고, 여러 명을 다른 순서로 지정한 부여가 겹쳐도 데드락이 발생하지 않는다")
	void concurrentGrantsAllLand() throws Exception {
		insertUser("credadmin2", "ADMIN", "ACTIVE", false);
		insertUser("credbusy1", "RESEARCHER", "ACTIVE", false);
		insertUser("credbusy2", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("credadmin2", PASSWORD));
		int first = userId("credbusy1");
		int second = userId("credbusy2");

		// 한 사람에게 10, 20, …, 80을 동시에 부여한다
		List<Request> single = new ArrayList<>();
		for (int i = 1; i <= 8; i++) {
			String amount = String.valueOf(i * 10);
			single.add(() -> grant(admin, List.of(first), "GRANT", amount, null));
		}
		assertThat(together(single)).containsOnly(201);
		assertThat(balance(first)).isEqualTo("360.00");
		assertThat(lines(first)).isEqualTo(8);
		// 항목마다 기록된 직후 잔액은 순서대로 누적된 값이라 여덟 개가 모두 다르고, 가장 큰 값이 최종 잔액 360이다
		assertThat(jdbcTemplate.queryForObject("SELECT count(DISTINCT balance_after) FROM credit_transaction "
				+ "WHERE user_id = ?", Integer.class, first)).isEqualTo(8);
		assertThat(jdbcTemplate.queryForObject("SELECT max(balance_after)::text FROM credit_transaction "
				+ "WHERE user_id = ?", String.class, first)).isEqualTo("360.00");

		// 두 사람을 서로 다른 순서로 지정한 부여 여섯 개
		List<Request> crossed = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			List<Integer> targets = i % 2 == 0 ? List.of(first, second) : List.of(second, first);
			crossed.add(() -> grant(admin, targets, "GRANT", "5", null));
		}
		assertThat(together(crossed)).containsOnly(201);
		assertThat(balance(first)).isEqualTo("390.00");
		assertThat(balance(second)).isEqualTo("30.00");
	}

	@Test
	@DisplayName("실행된 인스턴스가 끝나면 사용분이 정산된다. 원장에 사용분 항목 하나가 생기고 잔액이 줄며, 내 크레딧의 추정 잔액과 감소 속도도 그에 맞게 바뀐다")
	void endedInstanceIsSettled() throws Exception {
		insertUser("credadmin3", "ADMIN", "ACTIVE", false);
		insertUser("credrun", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("credadmin3", PASSWORD));
		String researcher = accessToken(login("credrun", PASSWORD));
		int user = userId("credrun");
		Stage stage = openNode(admin, "settle");
		int tier = createTier(admin, "cred-settle.micro", stage.gpuId());
		grant(admin, List.of(user), "GRANT", "1000", "연구 배정").andExpect(status().isCreated());

		// 실행 중인 인스턴스가 없으면 추정 잔액은 정산된 잔액 그대로다
		call(researcher, get(MY_CREDITS))
				.andExpect(content().string(containsString("\"balance\":1000.00")))
				.andExpect(content().string(containsString("\"burnRatePerHour\":0.00")))
				.andExpect(jsonPath("$.hoursLeft").value((Object) null));

		// 인스턴스를 만들고, Runner가 보낼 보고(배치 → 실행)를 상태 전이로 대신한다. 실행은 3시간 21분 7초 전에 시작한 것으로 한다
		int instance = create(researcher, tier, stage.imageId(), null);
		Instant startedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).minusSeconds(RUN_SECONDS);
		Placement placement = new Placement(gpuRepository.findById((long) stage.gpuId()).orElseThrow(), 1824, 25);
		assertThat(instanceService.transit((long) instance, InstanceTransition.provisioning(placement)).applied()).isTrue();
		// 배치만 되고 아직 실행 전이면 과금 중이 아니다
		call(researcher, get(MY_CREDITS)).andExpect(content().string(containsString("\"burnRatePerHour\":0.00")));
		assertThat(instanceService.transit((long) instance, InstanceTransition.running(null, startedAt)).applied()).isTrue();

		// 실행 중: 정산된 잔액은 그대로이고, 추정 잔액은 지금까지의 사용분(167.60과 그 뒤 몇 초)만큼 적다
		call(researcher, get(MY_CREDITS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.balance", allOf(greaterThan(832.0), lessThanOrEqualTo(832.4))))
				.andExpect(content().string(containsString("\"settledBalance\":1000.00")))
				.andExpect(content().string(containsString("\"burnRatePerHour\":50.00")))
				.andExpect(jsonPath("$.hoursLeft").value(16.6));

		// 종료를 요청해도 종료될 때까지는 과금 중이고, 원장에 사용분 항목은 아직 없다
		call(researcher, delete(INSTANCES + "/{id}", instance))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("STOPPING"));
		call(researcher, get(MY_CREDITS))
				.andExpect(content().string(containsString("\"settledBalance\":1000.00")))
				.andExpect(content().string(containsString("\"burnRatePerHour\":50.00")));
		assertThat(lines(user)).isEqualTo(1);

		// 종료됐다는 보고. 시작한 지 3시간 21분 7초 뒤에 끝났으므로 요율 50으로 167.60이다
		Instant endedAt = startedAt.plusSeconds(RUN_SECONDS);
		assertThat(instanceService.transit((long) instance, InstanceTransition.stopped(null, null, endedAt)).applied())
				.isTrue();
		Map<String, Object> usage = jdbcTemplate.queryForMap("SELECT type, amount::text AS amount, "
				+ "balance_after::text AS balance_after, instance_id, created_by, memo FROM credit_transaction "
				+ "WHERE user_id = ? AND type = 'USAGE'", user);
		assertThat(usage).containsEntry("amount", "-167.60").containsEntry("balance_after", "832.40")
				.containsEntry("created_by", null).containsEntry("memo", null);
		assertThat(((Number) usage.get("instance_id")).intValue()).isEqualTo(instance);
		assertThat(balance(user)).isEqualTo("832.40");

		// 끝난 뒤: 추정 잔액과 정산된 잔액이 같고 감소 속도는 0이다. 내 내역의 맨 위가 이번 사용분이다
		call(researcher, get(MY_CREDITS))
				.andExpect(content().string(containsString("\"balance\":832.40")))
				.andExpect(content().string(containsString("\"settledBalance\":832.40")))
				.andExpect(content().string(containsString("\"burnRatePerHour\":0.00")))
				.andExpect(jsonPath("$.hoursLeft").value((Object) null));
		call(researcher, get(MY_TRANSACTIONS))
				.andExpect(jsonPath("$.content[*].type").value(contains("USAGE", "GRANT")))
				.andExpect(content().string(containsString("\"amount\":-167.60")))
				.andExpect(content().string(containsString("\"balanceAfter\":832.40")))
				.andExpect(jsonPath("$.content[0].instance.id").value(instance))
				.andExpect(jsonPath("$.content[0].instance.sshUsername").value("credrun"))
				.andExpect(jsonPath("$.content[0].memo").value((Object) null));
		call(researcher, get(INSTANCES + "/{id}", instance))
				.andExpect(jsonPath("$.status").value("STOPPED"))
				.andExpect(content().string(containsString("\"accruedCredit\":167.60")));
		call(admin, get(ADMIN_TRANSACTIONS).param("userId", String.valueOf(user)).param("type", "USAGE"))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].user.studentNo").value("credrun"))
				.andExpect(jsonPath("$.content[0].instance.id").value(instance))
				.andExpect(jsonPath("$.content[0].createdBy").value((Object) null));

		// 같은 보고가 다시 와도 전이가 적용되지 않으므로 다시 정산하지 않는다
		assertThat(instanceService.transit((long) instance, InstanceTransition.stopped(null, null, endedAt.plusSeconds(60)))
				.applied()).isFalse();
		// 실행된 적 없이 끝난 인스턴스(거절)에는 과금하지 않는다
		int rejected = create(researcher, tier, stage.imageId(), "idle");
		assertThat(instanceService.transit((long) rejected, InstanceTransition.rejected("자리 없음", Instant.now()))
				.applied()).isTrue();
		assertThat(lines(user)).isEqualTo(2);
		assertThat(balance(user)).isEqualTo("832.40");
	}

	@Test
	@DisplayName("크레딧 강제가 켜져 있으면 추정 잔액이 0 이하인 사용자는 인스턴스를 만들 수 없고, 꺼져 있으면(기본) 만들 수 있다")
	void enforcedCreditBlocksCreation() throws Exception {
		insertUser("credadmin4", "ADMIN", "ACTIVE", false);
		insertUser("credstrict", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("credadmin4", PASSWORD));
		String researcher = accessToken(login("credstrict", PASSWORD));
		long user = userId("credstrict");
		Stage stage = openNode(admin, "strict");
		int tier = createTier(admin, "cred-strict.micro", stage.gpuId());
		// 강제를 켠 설정으로 만든 서비스. 설정값은 애플리케이션이 시작될 때 정해지므로 테스트에서는 이렇게 바꿔서 확인한다
		AppProperties enforcing = mock(AppProperties.class);
		when(enforcing.credit()).thenReturn(new AppProperties.Credit(true));
		CreditService strict = new CreditService(creditTransactionRepository, userService, enforcing, clock, outageService,
				allowanceService);

		// 잔액 0: 거절
		assertThatThrownBy(() -> strict.requireCredit(userRepository.findById(user).orElseThrow()))
				.isInstanceOfSatisfying(ApiException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INSUFFICIENT_CREDIT));
		assertThat(strict.summary(user).enforced()).isTrue();
		// 잔액 100: 통과
		grant(admin, List.of((int) user), "GRANT", "100", null).andExpect(status().isCreated());
		assertThatCode(() -> strict.requireCredit(userRepository.findById(user).orElseThrow())).doesNotThrowAnyException();
		// 정산된 잔액은 100이지만 실행 중인 인스턴스가 이미 150을 사용했다(요율 50으로 3시간): 추정 잔액이 0 아래라 거절
		jdbcTemplate.update("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
				+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) VALUES (?, ?, ?, ?, 'busy', "
				+ "'credstrict-busy', 'RUNNING', 1664, 1824, 50, 100, 'registry.test.example/credit:1', "
				+ "now() - interval '3 hours')", user, tier, stage.imageId(), stage.gpuId());
		assertThatThrownBy(() -> strict.requireCredit(userRepository.findById(user).orElseThrow()))
				.isInstanceOf(ApiException.class);
		assertThat(strict.summary(user).balance()).isNegative();

		// 강제가 꺼진 기본 설정에서는 같은 사용자가 그대로 만들 수 있다
		assertThat(creditService.summary(user).enforced()).isFalse();
		create(researcher, tier, stage.imageId(), null);
	}

	@Test
	@DisplayName("잠그기 전에 조회해 둔 계정이어도, 잠근 뒤에는 그사이 다른 요청이 바꾼 잔액을 기준으로 계산한다")
	void lockReadsTheBalanceAsOfTheLock() throws Exception {
		insertUser("credadmin5", "ADMIN", "ACTIVE", false);
		insertUser("credstale", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("credadmin5", PASSWORD));
		long user = userId("credstale");

		ExecutorService otherRequest = Executors.newSingleThreadExecutor();
		try {
			transactionTemplate.executeWithoutResult(tx -> {
				// 이 트랜잭션에서 계정을 먼저 조회해 둔다(이때 잔액은 0)
				User loaded = userRepository.findById(user).orElseThrow();
				assertThat(loaded.getCreditBalance()).isEqualByComparingTo("0");
				// 그사이 다른 요청이 500을 부여한다
				assertThat(await(otherRequest.submit(() -> grant(admin, List.of((int) user), "GRANT", "500", null)
						.andReturn().getResponse().getStatus()))).isEqualTo(201);
				// 잠그고 100을 차감한다. 조회해 둔 0이 아니라 500에서 차감되어야 한다
				User locked = userService.lock(user);
				assertThat(userService.addCredit(locked, new BigDecimal("-100.00"))).isEqualByComparingTo("400.00");
			});
		} finally {
			otherRequest.shutdownNow();
		}
		assertThat(balance((int) user)).isEqualTo("400.00");
	}

	/** 운영 중이고 온라인인 장비의 카드 한 장(RTX 2060 SUPER: 풀 7,784, 손실 160, 여유분 64)과 이미지 하나 */
	private record Stage(int gpuId, int imageId) {
	}

	/** 이미지는 API로 만든다. 테이블이 비어 있을 때 직접 넣으면 기본 이미지가 없는 상태로 남아, 첫 이미지가 기본 이미지가 되는 규칙에 어긋난다 */
	private Stage openNode(String admin, String key) throws Exception {
		int nodeId = insertNode("cred-" + key, "ACTIVE", null, 8);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (cred-" + key + ")", 8191, 160, 64), 0, 7784);
		int imageId = idOf(call(admin, post("/api/v1/admin/images"), "{\"name\": \"크레딧 시험 %s\", \"kind\": \"RUNTIME\", "
				.formatted(key) + "\"reference\": \"registry.test.example/cred:1\"}").andExpect(status().isCreated()));
		return new Stage(gpuId, imageId);
	}

	/** 요율 50인 티어를 API로 만들면서 카드에 자리 둘을 둔다. */
	private int createTier(String admin, String name, int gpuId) throws Exception {
		return idOf(call(admin, post("/api/v1/admin/tiers"), "{\"name\": \"%s\", \"usableMib\": 1664, \"diskQuotaGb\": 100, "
				.formatted(name) + "\"creditPerHour\": 50, \"gpuId\": %d, \"slots\": 2}".formatted(gpuId))
				.andExpect(status().isCreated()));
	}

	/** 인스턴스를 API로 만들고 id를 반환한다. 접수 상태(REQUESTED)로 만들어진다. */
	private int create(String token, int tierId, int imageId, String name) throws Exception {
		return idOf(call(token, post(INSTANCES), "{\"tierId\": %d, \"imageId\": %d, \"name\": %s}".formatted(tierId, imageId,
				name == null ? "null" : "\"" + name + "\"")).andExpect(status().isCreated()));
	}

	/** amount는 JSON 숫자로 그대로 넣는다. memo가 null이면 보내지 않는다. */
	private ResultActions grant(String token, List<Integer> userIds, String type, String amount, String memo)
			throws Exception {
		return call(token, post(GRANTS), "{\"userIds\": %s, \"type\": \"%s\", \"amount\": %s%s}".formatted(userIds, type,
				amount, memo == null ? "" : ", \"memo\": \"" + memo + "\""));
	}

	/** 정산된 잔액(users.credit_balance) */
	private String balance(int userId) {
		return jdbcTemplate.queryForObject("SELECT credit_balance::text FROM users WHERE id = ?", String.class, userId);
	}

	/** 사용자의 원장 항목 수 */
	private int lines(int userId) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM credit_transaction WHERE user_id = ?", Integer.class,
				userId);
	}

	/** 동시에 보낼 요청 하나 */
	private interface Request {
		ResultActions send() throws Exception;
	}

	/** 여러 요청을 한꺼번에 보내고 응답의 상태 코드를 모은다. */
	private List<Integer> together(List<Request> requests) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(requests.size());
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> sent = new ArrayList<>();
			for (Request request : requests) {
				sent.add(pool.submit(() -> {
					start.await();
					return request.send().andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> status : sent) {
				statuses.add(status.get());
			}
			return statuses;
		} finally {
			pool.shutdownNow();
		}
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static int idOf(ResultActions created) throws Exception {
		return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private static <T> T await(Future<T> future) {
		try {
			return future.get();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
