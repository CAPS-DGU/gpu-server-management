package CAPS.CAPS_GPU_Server_Manage.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.Payer;
import CAPS.CAPS_GPU_Server_Manage.credit.repository.CreditTransactionRepository;
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.credit.service.LabCreditService;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.event.service.LabCreditLowJob;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.LabPayStopJob;
import CAPS.CAPS_GPU_Server_Manage.lab.repository.LabRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;

/**
 * 연구실 크레딧(누가 내는지, 정산, 소진과 주 한도에 따른 중지, 1시간 전의 알림)과 구성원 관리(초대, 수락, 주 한도, 내보내기, 책임자 역할 넘기기)를
 * 실제 PostgreSQL에서 확인한다.
 */
class LabCreditIntegrationTest extends IntegrationTestSupport {

	@Autowired
	private LabPayStopJob stopJob;
	@Autowired
	private LabCreditLowJob lowJob;
	@Autowired
	private InstanceRepository instanceRepository;
	@Autowired
	private InstanceService instanceService;
	@Autowired
	private CreditService creditService;
	@Autowired
	private LabCreditService labCreditService;
	@Autowired
	private CreditTransactionRepository creditTransactionRepository;
	@Autowired
	private LabRepository labRepository;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private OutageService outageService;
	@Autowired
	private EventService eventService;
	@Autowired
	private TransactionTemplate transactionTemplate;
	@Autowired
	private Clock clock;

	@AfterEach
	void reset() {
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() "
				+ "WHERE status IN ('REQUESTED', 'PROVISIONING', 'RUNNING', 'STOPPING')");
	}

	/** 크레딧 강제가 켜진 배포의 설정. 테스트의 기본 설정은 꺼져 있다 */
	private static AppProperties enforcingProperties() {
		AppProperties properties = mock(AppProperties.class);
		when(properties.credit()).thenReturn(new AppProperties.Credit(true));
		return properties;
	}

	private LabPayStopJob enforcing() {
		return new LabPayStopJob(instanceRepository, instanceService, labCreditService, labRepository, eventService,
				enforcingProperties(), transactionTemplate, clock);
	}

	@Test
	@DisplayName("누가 내는지: 정하지 않으면 연구실 크레딧을 쓸 수 있을 때 연구실이 내고, 고르면 그대로다. 쓸 수 없는 연구실을 고르면 409다")
	void payer() throws Exception {
		Stage s = stage("lcp");
		insertUser("lcpadmin", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("lcpadmin", PASSWORD));
		int lab = insertLab("lcp 연구실");
		int member = member("lcpmem", lab, "0");
		int outsider = member("lcpout", null, "0");
		String memberToken = accessToken(login("lcpmem", PASSWORD));
		String outsiderToken = accessToken(login("lcpout", PASSWORD));

		// 주 크레딧이 0인 연구실: 연구실 크레딧이 없으므로 자신이 낸다
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lab.id").value(lab))
				.andExpect(jsonPath("$.head").value(false))
				.andExpect(jsonPath("$.members").value(nullValue()))
				.andExpect(content().string(containsString("\"weeklyCredits\":0.00")));
		mockMvc.perform(json(patch("/api/v1/admin/labs/" + lab + "/credits"), Map.of("weeklyCredits", 100))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("\"weeklyCredits\":100.00")))
				.andExpect(content().string(containsString("\"weeklyUsed\":0.00")));
		mockMvc.perform(json(patch("/api/v1/admin/labs/" + lab + "/credits"), Map.of("weeklyCredits", -1))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(json(patch("/api/v1/admin/labs/" + lab + "/credits"), Map.of("weeklyCredits", 5))
				.header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
				.andExpect(content().string(containsString("\"remaining\":100.00")))
				.andExpect(content().string(containsString("\"myAvailable\":100.00")));

		// 정하지 않으면 연구실이 낸다
		int first = create(memberToken, s, null, 201, null);
		assertThat(jdbcTemplate.queryForObject("SELECT paid_lab_id FROM instance WHERE id = ?", Integer.class, first)).isEqualTo(lab);
		mockMvc.perform(get("/api/v1/instances/" + first).header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
				.andExpect(jsonPath("$.paidLab.id").value(lab))
				.andExpect(jsonPath("$.paidLab.name").value("lcp 연구실"));
		reset();
		// 자신의 크레딧을 고르면 연구실이 내지 않고, 그 이름의 설정으로 남아 다시 시작할 때도 같다
		int second = create(memberToken, s, "PERSONAL", 201, null);
		assertThat(jdbcTemplate.queryForObject("SELECT paid_lab_id FROM instance WHERE id = ?", Integer.class, second)).isNull();
		mockMvc.perform(get("/api/v1/instances/" + second).header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
				.andExpect(jsonPath("$.paidLab").value(nullValue()))
				.andExpect(jsonPath("$.settings.payPersonal").value(true));
		reset();
		int again = create(memberToken, s, null, 201, null);
		assertThat(jdbcTemplate.queryForObject("SELECT paid_lab_id FROM instance WHERE id = ?", Integer.class, again)).isNull();
		reset();
		// 설정에서 바꾸면 다음에 시작할 때 연구실이 낸다. 이번만 고른 것(payerOnce)은 설정을 바꾸지 않는다
		mockMvc.perform(json(patch("/api/v1/instances/" + again + "/settings"), Map.of("payPersonal", false))
				.header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.payPersonal").value(false));
		Map<String, Object> once = new HashMap<>(Map.of("tierId", s.option(), "imageId", s.image(), "name", "work", "payer", "PERSONAL", "payerOnce", true));
		int onceId = JsonPath.read(mockMvc.perform(json(post("/api/v1/instances"), once).header(HttpHeaders.AUTHORIZATION, bearer(memberToken)))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
		assertThat(jdbcTemplate.queryForObject("SELECT paid_lab_id FROM instance WHERE id = ?", Integer.class, onceId)).isNull();
		reset();
		int back = create(memberToken, s, null, 201, null);
		assertThat(jdbcTemplate.queryForObject("SELECT paid_lab_id FROM instance WHERE id = ?", Integer.class, back)).isEqualTo(lab);
		reset();

		// 소속이 없는 사용자: 연구실을 고르면 409, 정하지 않으면 자신이 낸다
		create(outsiderToken, s, "LAB", 409, "LAB_CREDIT_UNAVAILABLE");
		int third = create(outsiderToken, s, null, 201, null);
		assertThat(jdbcTemplate.queryForObject("SELECT paid_lab_id FROM instance WHERE id = ?", Integer.class, third)).isNull();
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(outsiderToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lab").value(nullValue()))
				.andExpect(jsonPath("$.received.length()").value(0));

		// 이번 주 연구실 크레딧을 다 썼다: 크레딧 강제가 켜진 배포에서는 연구실이 낼 차례면 409다(자신의 크레딧으로 조용히 넘기지 않는다).
		// 자신이 내기로 한 인스턴스와 이번만 자신이 내는 요청은 그대로 된다
		jdbcTemplate.update("INSERT INTO credit_transaction (user_id, type, amount, balance_after, instance_id, lab_id, lab_amount) "
				+ "VALUES (?, 'USAGE', 0, 0, ?, ?, -100)", member, first, lab);
		LabCreditService strict = new LabCreditService(creditTransactionRepository, labRepository, outageService,
				enforcingProperties());
		transactionTemplate.executeWithoutResult(status -> {
			var user = userRepository.findById((long) member).orElseThrow();
			assertThat(strict.payerFor(user, Payer.PERSONAL, false, Instant.now())).isNull();
			assertThat(strict.payerFor(user, null, true, Instant.now())).isNull();
			for (Payer wanted : new Payer[] { null, Payer.LAB }) {
				assertThatThrownBy(() -> strict.payerFor(user, wanted, false, Instant.now()))
						.isInstanceOfSatisfying(ApiException.class,
								e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LAB_CREDIT_UNAVAILABLE));
			}
			assertThat(strict.payerFor(userRepository.findById((long) outsider).orElseThrow(), null, false, Instant.now())).isNull();
		});
	}

	@Test
	@DisplayName("연구실 크레딧을 다 쓰면 연구실이 내는 인스턴스만 LAB_CREDIT_EXHAUSTED로 중지하고, 정산은 연구실의 남은 양까지만 한다. 사용자의 잔액은 그대로다")
	void stopsAndSettlesAgainstTheLab() throws Exception {
		Stage s = stage("lcs");
		int lab = insertLab("lcs 연구실");
		jdbcTemplate.update("UPDATE lab SET weekly_credits = 100 WHERE id = ?", lab);
		int a = member("lcsa", lab, "1000");
		int b = member("lcsb", lab, "0");
		// a: 연구실이 내는 것(요율 50, 3시간 = 150)과 자신이 내는 것(요율 50, 1시간 = 50). b: 연구실이 내는 요율 0
		int byLab = running(s, a, "lab", "50", 180, lab);
		int own = running(s, a, "own", "50", 60, null);
		int free = running(s, b, "free", "0", 180, lab);

		// 연구실이 내는 것은 사용자의 추정 잔액과 감소 속도에 들어가지 않는다
		assertThat(creditService.summary((long) a).balance()).isBetween(new BigDecimal("949.50"), new BigDecimal("950.00"));
		assertThat(creditService.summary((long) a).burnRatePerHour()).isEqualByComparingTo("50");

		// 크레딧 강제가 꺼진 배포에서는 중지하지 않는다
		stopJob.run();
		assertThat(statusOf(byLab)).isEqualTo("RUNNING");

		enforcing().run();
		enforcing().run();
		assertThat(jdbcTemplate.queryForMap("SELECT status, end_reason, end_message FROM instance WHERE id = ?", byLab))
				.containsEntry("status", "STOPPING").containsEntry("end_reason", "LAB_CREDIT_EXHAUSTED")
				.containsEntry("end_message", "이번 주 연구실 크레딧이 모두 소진되어 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 내 크레딧으로 다시 시작할 수 있습니다.");
		assertThat(events("LAB_CREDIT_STOPPED", a)).isEqualTo(1);
		assertThat(statusOf(own)).isEqualTo("RUNNING");
		assertThat(statusOf(free)).isEqualTo("RUNNING");

		// 정산: 연구실의 남은 양(100)까지만 기록하고, 사용자의 잔액은 바뀌지 않는다
		assertThat(instanceService.transit((long) byLab, InstanceTransition.stopped(null, null, Instant.now())).applied()).isTrue();
		assertThat(jdbcTemplate.queryForMap("SELECT amount, lab_amount, lab_id, balance_after FROM credit_transaction WHERE instance_id = ?", byLab))
				.containsEntry("amount", new BigDecimal("0.00")).containsEntry("lab_amount", new BigDecimal("-100.00"))
				.containsEntry("lab_id", (long) lab).containsEntry("balance_after", new BigDecimal("1000.00"));
		assertThat(jdbcTemplate.queryForObject("SELECT credit_balance FROM users WHERE id = ?", BigDecimal.class, a))
				.isEqualByComparingTo("1000");

		String token = accessToken(login("lcsa", PASSWORD));
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(content().string(containsString("\"used\":100.00")))
				.andExpect(content().string(containsString("\"remaining\":0.00")))
				.andExpect(content().string(containsString("\"myUsed\":100.00")));
		mockMvc.perform(get("/api/v1/labs/mine/usage").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].instance.id").value(byLab))
				.andExpect(jsonPath("$.content[0].member.id").value(a))
				.andExpect(content().string(containsString("\"amount\":-100.00")));
		mockMvc.perform(get("/api/v1/users/me/credits/transactions").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(jsonPath("$.content[0].lab.id").value(lab))
				.andExpect(content().string(containsString("\"labAmount\":-100.00")));
		// 다른 구성원은 자신의 것만 본다(없다)
		mockMvc.perform(get("/api/v1/labs/mine/usage").header(HttpHeaders.AUTHORIZATION, bearer(accessToken(login("lcsb", PASSWORD)))))
				.andExpect(jsonPath("$.content.length()").value(0));
	}

	@Test
	@DisplayName("주 한도를 다 쓴 구성원의 인스턴스는 LAB_LIMIT_REACHED로 중지하고, 한도가 없는 구성원은 그대로다")
	void stopsAtTheMemberLimit() {
		Stage s = stage("lcl");
		int lab = insertLab("lcl 연구실");
		jdbcTemplate.update("UPDATE lab SET weekly_credits = 1000 WHERE id = ?", lab);
		int limited = member("lcllim", lab, "0");
		int free = member("lclfree", lab, "0");
		jdbcTemplate.update("UPDATE users SET lab_weekly_limit = 20 WHERE id = ?", limited);
		int over = running(s, limited, "over", "50", 60, lab);
		int fine = running(s, free, "fine", "50", 60, lab);

		enforcing().run();

		assertThat(jdbcTemplate.queryForMap("SELECT status, end_reason FROM instance WHERE id = ?", over))
				.containsEntry("status", "STOPPING").containsEntry("end_reason", "LAB_LIMIT_REACHED");
		assertThat(events("LAB_CREDIT_STOPPED", limited)).isEqualTo(1);
		assertThat(statusOf(fine)).isEqualTo("RUNNING");
	}

	@Test
	@DisplayName("1시간 안에 소진되면 실행 중인 구성원과 책임자에게, 주 한도에 닿으면 그 구성원에게 한 번씩 알린다")
	void warnsAnHourBefore() {
		Stage s = stage("lcw");
		int lab = insertLab("lcw 연구실");
		jdbcTemplate.update("UPDATE lab SET weekly_credits = 100 WHERE id = ?", lab);
		int head = member("lcwhead", lab, "0");
		jdbcTemplate.update("UPDATE users SET lab_head = TRUE WHERE id = ?", head);
		int runner = member("lcwrun", lab, "0");
		int idle = member("lcwidle", lab, "0");
		// 요율 50으로 90분: 75를 썼고 25가 남았다(30분)
		running(s, runner, "work", "50", 90, lab);

		int other = insertLab("lcw 둘째 연구실");
		jdbcTemplate.update("UPDATE lab SET weekly_credits = 1000 WHERE id = ?", other);
		int limited = member("lcwlim", other, "0");
		jdbcTemplate.update("UPDATE users SET lab_weekly_limit = 60 WHERE id = ?", limited);
		// 요율 50으로 60분: 한도 60 중 50을 썼다(12분)
		running(s, limited, "work", "50", 60, other);

		lowJob.run();
		lowJob.run();

		assertThat(events("LAB_CREDIT_LOW", runner)).isEqualTo(1);
		assertThat(events("LAB_CREDIT_LOW", head)).isEqualTo(1);
		assertThat(events("LAB_CREDIT_LOW", idle)).isZero();
		assertThat(events("LAB_LIMIT_LOW", limited)).isEqualTo(1);
		assertThat(events("LAB_CREDIT_LOW", limited)).isZero();
		assertThat(events("LAB_LIMIT_LOW", runner)).isZero();
	}

	@Test
	@DisplayName("책임자 지정 → 초대 → 수락 → 주 한도 → 내보내기(1시간 뒤 중지) → 책임자 역할 넘기기. 책임자가 아니면 403이다")
	void membership() throws Exception {
		Stage s = stage("lcm");
		insertUser("lcmadmin", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("lcmadmin", PASSWORD));
		int lab = insertLab("lcm 연구실");
		int other = insertLab("lcm 둘째 연구실");
		jdbcTemplate.update("UPDATE lab SET weekly_credits = 500 WHERE id IN (?, ?)", lab, other);
		int head = member("lcmhead", null, "0");
		int invited = member("lcminv", null, "0");
		int second = member("lcmsec", lab, "0");
		insertUser("lcmpend", "RESEARCHER", "PENDING", false);
		String headToken = accessToken(login("lcmhead", PASSWORD));
		String invitedToken = accessToken(login("lcminv", PASSWORD));
		String secondToken = accessToken(login("lcmsec", PASSWORD));

		// 관리자가 책임자를 지정한다. 소속이 없으면 지정할 수 없다
		mockMvc.perform(json(patch("/api/v1/admin/users/" + head), Map.of("labHead", true))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isBadRequest());
		Map<String, Object> appoint = new HashMap<>();
		appoint.put("labId", lab);
		appoint.put("labHead", true);
		mockMvc.perform(json(patch("/api/v1/admin/users/" + head), appoint).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.labHead").value(true))
				.andExpect(jsonPath("$.lab.id").value(lab));
		mockMvc.perform(get("/api/v1/admin/labs").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$[?(@.id == " + lab + ")].heads[0].id").value(head))
				.andExpect(jsonPath("$[?(@.id == " + lab + ")].memberCount").value(2));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(jsonPath("$.labHead").value(true));

		// 초대: 책임자만, 사용 중인 계정만, 한 사람에게 하나만
		mockMvc.perform(json(post("/api/v1/labs/mine/invitations"), Map.of("studentNo", "lcminv"))
				.header(HttpHeaders.AUTHORIZATION, bearer(secondToken)))
				.andExpect(status().isForbidden());
		String sent = mockMvc.perform(json(post("/api/v1/labs/mine/invitations"), Map.of("studentNo", " lcminv "))
				.header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.studentNo").value("lcminv"))
				.andExpect(jsonPath("$.invitedBy").value("시험 계정"))
				.andReturn().getResponse().getContentAsString();
		int invitation = JsonPath.read(sent, "$.id");
		invite(headToken, "lcminv", 409, "LAB_INVITATION_DUPLICATED");
		invite(headToken, "lcmnobody", 404, "LAB_INVITEE_NOT_FOUND");
		invite(headToken, "lcmpend", 404, "LAB_INVITEE_NOT_FOUND");
		invite(headToken, "lcmsec", 409, "LAB_ALREADY_MEMBER");
		assertThat(events("LAB_INVITED", invited)).isEqualTo(1);

		// 초대받은 사람: 받은 초대가 보이고, 남의 초대는 없는 것과 같다. 수락하면 구성원이 된다
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(invitedToken)))
				.andExpect(jsonPath("$.lab").value(nullValue()))
				.andExpect(jsonPath("$.received[0].id").value(invitation))
				.andExpect(jsonPath("$.received[0].lab.name").value("lcm 연구실"));
		mockMvc.perform(post("/api/v1/labs/invitations/" + invitation + "/accept").header(HttpHeaders.AUTHORIZATION, bearer(secondToken)))
				.andExpect(status().isNotFound());
		mockMvc.perform(post("/api/v1/labs/invitations/" + invitation + "/accept").header(HttpHeaders.AUTHORIZATION, bearer(invitedToken)))
				.andExpect(status().isNoContent());
		mockMvc.perform(post("/api/v1/labs/invitations/" + invitation + "/accept").header(HttpHeaders.AUTHORIZATION, bearer(invitedToken)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAB_INVITATION_CLOSED"));
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(invitedToken)))
				.andExpect(jsonPath("$.lab.id").value(lab))
				.andExpect(jsonPath("$.heads[0].id").value(head))
				.andExpect(jsonPath("$.members").value(nullValue()))
				.andExpect(jsonPath("$.received.length()").value(0));

		// 책임자: 구성원과 주 한도
		mockMvc.perform(json(put("/api/v1/labs/mine/members/" + invited + "/weekly-limit"), Map.of("weeklyLimit", 30))
				.header(HttpHeaders.AUTHORIZATION, bearer(secondToken)))
				.andExpect(status().isForbidden());
		mockMvc.perform(json(put("/api/v1/labs/mine/members/" + invited + "/weekly-limit"), Map.of("weeklyLimit", 30))
				.header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isNoContent());
		// 요율 0.6으로 10분: 0.10을 썼다
		int byLab = running(s, invited, "work", "0.6", 10, lab);
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(jsonPath("$.head").value(true))
				.andExpect(jsonPath("$.members.length()").value(3))
				.andExpect(jsonPath("$.members[0].id").value(head))
				.andExpect(jsonPath("$.members[?(@.id == " + invited + ")].weeklyLimit").value(30.0))
				.andExpect(jsonPath("$.members[?(@.id == " + invited + ")].running").value(1))
				.andExpect(jsonPath("$.invitations.length()").value(0));
		mockMvc.perform(get("/api/v1/labs/mine").header(HttpHeaders.AUTHORIZATION, bearer(invitedToken)))
				.andExpect(content().string(containsString("\"myWeeklyLimit\":30.00")))
				.andExpect(content().string(containsString("\"myUsed\":0.10")))
				.andExpect(content().string(containsString("\"myAvailable\":29.90")));
		Map<String, Object> noLimit = new HashMap<>();
		noLimit.put("weeklyLimit", null);
		mockMvc.perform(json(put("/api/v1/labs/mine/members/" + invited + "/weekly-limit"), noLimit)
				.header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForObject("SELECT lab_weekly_limit FROM users WHERE id = ?", BigDecimal.class, invited)).isNull();

		// 내보내기: 책임자는 내보낼 수 없다. 내보낸 사람의 연구실 크레딧 인스턴스는 1시간 뒤에 중지된다
		mockMvc.perform(delete("/api/v1/labs/mine/members/" + head).header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(delete("/api/v1/labs/mine/members/" + invited).header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForObject("SELECT lab_id FROM users WHERE id = ?", Integer.class, invited)).isNull();
		assertThat(jdbcTemplate.queryForObject(
				"SELECT pay_ends_at BETWEEN now() + interval '59 minutes' AND now() + interval '61 minutes' FROM instance WHERE id = ?",
				Boolean.class, byLab)).isTrue();
		assertThat(events("LAB_MEMBER_REMOVED", invited)).isEqualTo(1);
		mockMvc.perform(get("/api/v1/instances/" + byLab).header(HttpHeaders.AUTHORIZATION, bearer(invitedToken)))
				.andExpect(jsonPath("$.payEndsAt").exists())
				.andExpect(jsonPath("$.paidLab.id").value(lab));
		stopJob.run();
		assertThat(statusOf(byLab)).isEqualTo("RUNNING");
		jdbcTemplate.update("UPDATE instance SET pay_ends_at = now() - interval '1 second' WHERE id = ?", byLab);
		stopJob.run();
		assertThat(jdbcTemplate.queryForMap("SELECT status, end_reason FROM instance WHERE id = ?", byLab))
				.containsEntry("status", "STOPPING").containsEntry("end_reason", "LAB_REMOVED");
		assertThat(events("LAB_CREDIT_STOPPED", invited)).isEqualTo(1);

		// 책임자 역할 넘기기: 넘긴 사람은 구성원으로 남고 더는 책임자의 일을 할 수 없다
		mockMvc.perform(post("/api/v1/labs/mine/members/" + head + "/head").header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(post("/api/v1/labs/mine/members/" + second + "/head").header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForObject("SELECT lab_head FROM users WHERE id = ?", Boolean.class, second)).isTrue();
		assertThat(jdbcTemplate.queryForObject("SELECT lab_head FROM users WHERE id = ?", Boolean.class, head)).isFalse();
		invite(headToken, "lcminv", 403, "FORBIDDEN");

		// 책임자는 다른 연구실의 초대를 수락할 수 없다. 거절은 할 수 있고, 닫힌 초대는 409다
		int fromOther = jdbcTemplate.queryForObject("INSERT INTO lab_invitation (lab_id, user_id, expires_at) "
				+ "VALUES (?, ?, now() + interval '7 days') RETURNING id", Integer.class, other, second);
		mockMvc.perform(post("/api/v1/labs/invitations/" + fromOther + "/accept").header(HttpHeaders.AUTHORIZATION, bearer(secondToken)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAB_HEAD_CANNOT_MOVE"));
		mockMvc.perform(post("/api/v1/labs/invitations/" + fromOther + "/decline").header(HttpHeaders.AUTHORIZATION, bearer(secondToken)))
				.andExpect(status().isNoContent());
		mockMvc.perform(post("/api/v1/labs/invitations/" + fromOther + "/decline").header(HttpHeaders.AUTHORIZATION, bearer(secondToken)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAB_INVITATION_CLOSED"));

		// 구성원이 다른 연구실의 초대를 수락하면 옮긴다. 기한이 지난 초대는 수락할 수 없고, 다시 초대하면 새 초대가 만들어진다
		int expired = jdbcTemplate.queryForObject("INSERT INTO lab_invitation (lab_id, user_id, created_at, expires_at) "
				+ "VALUES (?, ?, now() - interval '8 days', now() - interval '1 day') RETURNING id", Integer.class, lab, invited);
		mockMvc.perform(post("/api/v1/labs/invitations/" + expired + "/accept").header(HttpHeaders.AUTHORIZATION, bearer(invitedToken)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAB_INVITATION_CLOSED"));
		invite(secondToken, "lcminv", 201, null);
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM lab_invitation WHERE id = ?", String.class, expired)).isEqualTo("EXPIRED");
		int toOther = jdbcTemplate.queryForObject("INSERT INTO lab_invitation (lab_id, user_id, expires_at) "
				+ "VALUES (?, ?, now() + interval '7 days') RETURNING id", Integer.class, other, head);
		mockMvc.perform(post("/api/v1/labs/invitations/" + toOther + "/accept").header(HttpHeaders.AUTHORIZATION, bearer(headToken)))
				.andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForObject("SELECT lab_id FROM users WHERE id = ?", Integer.class, head)).isEqualTo(other);

		// 관리자가 소속을 바꿔도 전 연구실이 내던 인스턴스는 1시간 뒤에 중지되고, 책임자 지정은 해제된다
		int secondRun = running(s, second, "work", "50", 6, lab);
		Map<String, Object> move = new HashMap<>();
		move.put("labId", null);
		mockMvc.perform(json(patch("/api/v1/admin/users/" + second), move).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.labHead").value(false))
				.andExpect(jsonPath("$.lab").value(nullValue()));
		assertThat(jdbcTemplate.queryForObject("SELECT pay_ends_at IS NOT NULL FROM instance WHERE id = ?", Boolean.class, secondRun)).isTrue();
		assertThat(events("LAB_MEMBER_REMOVED", second)).isEqualTo(1);
	}

	private void invite(String token, String studentNo, int expected, String code) throws Exception {
		var result = mockMvc.perform(json(post("/api/v1/labs/mine/invitations"), Map.of("studentNo", studentNo))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().is(expected));
		if (code != null) {
			result.andExpect(jsonPath("$.code").value(code));
		}
	}

	/** 인스턴스를 만든다. payer가 null이면 보내지 않는다. 만들어졌으면 id를, 아니면 0을 반환한다 */
	private int create(String token, Stage s, String payer, int expected, String code) throws Exception {
		Map<String, Object> body = new HashMap<>();
		body.put("tierId", s.option());
		body.put("imageId", s.image());
		body.put("name", "work");
		if (payer != null) {
			body.put("payer", payer);
		}
		var result = mockMvc.perform(json(post("/api/v1/instances"), body).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().is(expected));
		if (code != null) {
			result.andExpect(jsonPath("$.code").value(code));
			return 0;
		}
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private String statusOf(int instance) {
		return jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, instance);
	}

	private int events(String type, int user) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = ? AND user_id = ?", Integer.class, type, user);
	}

	private record Stage(int gpu, int tier, int image, int option) {
	}

	private Stage stage(String key) {
		int node = insertNode(key, "ACTIVE", null, 8);
		setHeartbeatSecondsAgo(node, 0);
		int model = insertGpuModel("LC card " + key, 12288, 200, 64);
		int gpu = insertGpu(node, model, 0, 12000);
		int tier = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour) VALUES (?, 2048, 20, 50) RETURNING id",
				Integer.class, key + ".small");
		int image = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES (?, 'RUNTIME', 'r.example/lc:1') RETURNING id",
				Integer.class, "lc " + key);
		int option = insertTestOption(key + ".option", 2048, "1", gpu);
		return new Stage(gpu, tier, image, option);
	}

	/** 잔액이 있는 연구자. lab이 null이면 소속이 없다. 원장에도 같은 금액의 부여를 남겨 원장의 합이 잔액과 같게 한다 */
	private int member(String studentNo, Integer lab, String balance) {
		insertUser(studentNo, "RESEARCHER", "ACTIVE", false);
		int id = userId(studentNo);
		jdbcTemplate.update("UPDATE users SET credit_balance = ?::numeric, lab_id = ? WHERE id = ?", balance, lab, id);
		if (new BigDecimal(balance).signum() > 0) {
			jdbcTemplate.update("INSERT INTO credit_transaction (user_id, type, amount, balance_after) VALUES (?, 'GRANT', ?::numeric, ?::numeric)",
					id, balance, balance);
		}
		return id;
	}

	/** 실행 중인 인스턴스. lab이 있으면 그 연구실이 낸다 */
	private int running(Stage s, int user, String name, String rate, int minutesAgo, Integer lab) {
		String studentNo = jdbcTemplate.queryForObject("SELECT student_no FROM users WHERE id = ?", String.class, user);
		return jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
				+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at, paid_lab_id) VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', 2048, 2248, "
				+ "?::numeric, 20, 'r.example/lc:1', now() - make_interval(mins => ?), ?) RETURNING id", Integer.class, user, s.tier(), s.image(),
				s.gpu(), name, studentNo + "-" + name + "-" + Long.toHexString(System.nanoTime() & 0xffff), rate, minutesAgo, lab);
	}
}
