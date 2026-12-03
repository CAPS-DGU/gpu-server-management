package CAPS.CAPS_GPU_Server_Manage.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 명단 일괄 처리: 신입생 계정 만들기(초기 비밀번호, 첫 로그인에서 변경과 동의, 14일 기한), 졸업·휴학 명단으로 휴면(인스턴스 중지, 로그인 거절),
 * 복학 명단으로 활성화, 그리고 기록.
 */
class AccountBatchIntegrationTest extends IntegrationTestSupport {

	private static final String BATCHES = "/api/v1/admin/account-batches";
	private String admin;

	@BeforeEach
	void admin() throws Exception {
		jdbcTemplate.update("DELETE FROM users WHERE student_no = 'batchadm'");
		insertUser("batchadm", "ADMIN", "ACTIVE", false);
		admin = accessToken(login("batchadm", PASSWORD));
	}

	@Test
	@DisplayName("계정 만들기: 미리 보기는 아무것도 바꾸지 않고, 적용하면 바로 쓸 수 있는 계정을 만들며, 첫 로그인에서 비밀번호를 바꾸고 동의해야 한다")
	void createAccounts() throws Exception {
		insertUser("fresh0", "STUDENT", "ACTIVE", false);
		List<Map<String, Object>> rows = List.of(
				row(2, "Fresh1", "신입 하나", "Start-pass11"),
				row(3, "fresh2", "신입 둘", "short"),
				row(4, "fresh0", "이미 있음", "Start-pass11"),
				row(5, "fresh1", "중복", "Start-pass11"),
				row(6, "학번아님", "형식", "Start-pass11"));
		Map<String, Object> body = Map.of("operation", "CREATE", "label", "2027 신입생", "fileName", "freshmen.xlsx", "rows", rows);
		call(post(BATCHES + "/preview"), body)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.applicable").value(1))
				.andExpect(jsonPath("$.rows[0].studentNo").value("fresh1"))
				.andExpect(jsonPath("$.rows[0].outcome").value("CREATED"))
				.andExpect(jsonPath("$.rows[1].outcome").value("WEAK_PASSWORD"))
				.andExpect(jsonPath("$.rows[2].outcome").value("EXISTS"))
				.andExpect(jsonPath("$.rows[3].outcome").value("DUPLICATE"))
				.andExpect(jsonPath("$.rows[4].outcome").value("INVALID_STUDENT_NO"));
		assertThat(count("fresh1")).isZero();

		call(post(BATCHES), body).andExpect(status().isCreated()).andExpect(jsonPath("$.applied").value(1))
				.andExpect(jsonPath("$.total").value(5));
		assertThat(jdbcTemplate.queryForMap("SELECT status, role, must_change_password, consent_version, approved_via "
				+ "FROM users WHERE student_no = 'fresh1'"))
				.containsEntry("status", "ACTIVE").containsEntry("role", "STUDENT")
				.containsEntry("must_change_password", true).containsEntry("consent_version", null)
				.containsEntry("approved_via", "명단: 2027 신입생");

		// 첫 로그인: 비밀번호를 바꾸기 전에는 내 정보와 비밀번호 변경만, 동의가 필요하다
		String token = accessToken(login("fresh1", "Start-pass11"));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(jsonPath("$.mustChangePassword").value(true))
				.andExpect(jsonPath("$.consentNeeded").value(true))
				.andExpect(jsonPath("$.initialPasswordExpiresAt").exists());
		Map<String, Object> change = new HashMap<>(Map.of("currentPassword", "Start-pass11", "newPassword", "Mine-pass22"));
		mockMvc.perform(json(patch("/api/v1/users/me/password"), change).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isBadRequest());
		change.put("consent", true);
		mockMvc.perform(json(patch("/api/v1/users/me/password"), change).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForMap("SELECT consent_version, initial_password_expires_at FROM users WHERE student_no = 'fresh1'"))
				.containsEntry("initial_password_expires_at", null)
				.extractingByKey("consent_version").isNotNull();
	}

	@Test
	@DisplayName("모두 같은 초기 비밀번호로 만든 계정은 14일이 지나면 그 비밀번호로 로그인할 수 없다")
	void sharedInitialPasswordExpires() throws Exception {
		Map<String, Object> body = Map.of("operation", "CREATE", "label", "2027 신입생 공통", "sharedPassword", "Dongguk2027",
				"rows", List.of(row(2, "shared1", "공통 하나", null), row(3, "shared2", "공통 둘", null)));
		call(post(BATCHES), body).andExpect(status().isCreated()).andExpect(jsonPath("$.applied").value(2));
		login("shared1", "Dongguk2027");
		jdbcTemplate.update("UPDATE users SET initial_password_expires_at = now() - interval '1 minute' WHERE student_no = 'shared2'");
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "shared2", "password", "Dongguk2027")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("INITIAL_PASSWORD_EXPIRED"));
		// 약한 공통 비밀번호는 거절한다
		call(post(BATCHES + "/preview"), Map.of("operation", "CREATE", "label", "x", "sharedPassword", "1234",
				"rows", List.of(row(2, "shared3", "공통 셋", null)))).andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("가입 크레딧: 파일에 적은 줄만 그만큼 주고 크레딧 내역에 부여로 남긴다. 비었거나 0이면 주지 않고, 숫자가 아니면 그 줄은 만들지 않는다")
	void startingCreditsFromTheFile() throws Exception {
		List<Map<String, Object>> rows = List.of(
				creditRow(2, "credone", "크레딧 하나", "10"),
				creditRow(3, "credtwo", "크레딧 둘", "1,250.5"),
				creditRow(4, "crednone", "크레딧 없음", ""),
				creditRow(5, "credzero", "크레딧 영", "0"),
				creditRow(6, "credbad", "크레딧 글자", "많이"),
				creditRow(7, "credneg", "크레딧 음수", "-5"),
				creditRow(8, "credfine", "크레딧 소수", "0.123"),
				creditRow(9, "credhuge", "크레딧 초과", "1000000.01"));
		Map<String, Object> body = Map.of("operation", "CREATE", "label", "2027 신입생 크레딧", "sharedPassword", "Dongguk2027",
				"rows", rows);
		call(post(BATCHES + "/preview"), body)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.applicable").value(4))
				.andExpect(jsonPath("$.rows[0].outcome").value("CREATED"))
				.andExpect(jsonPath("$.rows[0].credits").value(10.0))
				.andExpect(jsonPath("$.rows[1].credits").value(1250.5))
				.andExpect(jsonPath("$.rows[2].outcome").value("CREATED"))
				.andExpect(jsonPath("$.rows[2].credits").doesNotExist())
				.andExpect(jsonPath("$.rows[3].credits").doesNotExist())
				.andExpect(jsonPath("$.rows[4].outcome").value("INVALID_CREDITS"))
				.andExpect(jsonPath("$.rows[5].outcome").value("INVALID_CREDITS"))
				.andExpect(jsonPath("$.rows[6].outcome").value("INVALID_CREDITS"))
				.andExpect(jsonPath("$.rows[7].outcome").value("INVALID_CREDITS"));
		assertThat(count("credone")).isZero();

		int batch = objectMapper.readTree(call(post(BATCHES), body).andExpect(status().isCreated())
				.andExpect(jsonPath("$.applied").value(4)).andReturn().getResponse().getContentAsString()).get("id").asInt();
		assertThat(balance("credone")).isEqualByComparingTo("10");
		assertThat(balance("credtwo")).isEqualByComparingTo("1250.50");
		assertThat(balance("crednone")).isEqualByComparingTo("0");
		assertThat(balance("credzero")).isEqualByComparingTo("0");
		assertThat(count("credbad") + count("credneg") + count("credfine") + count("credhuge")).isZero();
		// 원장에는 부여로 남고, 사유는 승인할 때의 가입 크레딧과 같다. 주지 않은 계정에는 항목이 없다
		assertThat(jdbcTemplate.queryForMap("SELECT t.type, t.amount::text AS amount, t.balance_after::text AS balance_after, t.memo, "
				+ "a.student_no AS by FROM credit_transaction t JOIN users u ON u.id = t.user_id JOIN users a ON a.id = t.created_by "
				+ "WHERE u.student_no = 'credone'"))
				.containsEntry("type", "GRANT").containsEntry("amount", "10.00").containsEntry("balance_after", "10.00")
				.containsEntry("memo", "Starting credits").containsEntry("by", "batchadm");
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM credit_transaction t JOIN users u ON u.id = t.user_id "
				+ "WHERE u.student_no IN ('crednone', 'credzero')", Integer.class)).isZero();
		// 기록에도 줄마다 준 크레딧이 남는다
		call(get(BATCHES + "/" + batch), null).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].credits").value(10.0))
				.andExpect(jsonPath("$.items[2].credits").doesNotExist())
				.andExpect(jsonPath("$.items[4].outcome").value("INVALID_CREDITS"));
	}

	@Test
	@DisplayName("휴면: 졸업 명단으로 바꾸면 실행 중인 인스턴스를 멈추고 로그인과 토큰을 거절한다. 이름이 다르거나 관리자면 건너뛰고, 복학 명단으로 다시 활성화한다")
	void dormantAndBack() throws Exception {
		insertUser("grad1", "STUDENT", "ACTIVE", false);
		jdbcTemplate.update("UPDATE users SET name = '졸업 하나' WHERE student_no = 'grad1'");
		insertUser("grad2", "STUDENT", "ACTIVE", false);
		String gradToken = accessToken(login("grad1", PASSWORD));
		int tierId = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour) "
				+ "VALUES ('batch.small', 1024, 10, 1) RETURNING id", Integer.class);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES ('일괄 시험', 'RUNTIME', "
				+ "'registry.test.example/batch:1') RETURNING id", Integer.class);
		int instanceId = jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, "
				+ "usable_mib, credit_per_hour, disk_quota_gb, image_reference) VALUES (?, ?, ?, 'grad1', 'REQUESTED', 1024, 1, 10, "
				+ "'registry.test.example/batch:1') RETURNING id", Integer.class, userId("grad1"), tierId, imageId);

		Map<String, Object> body = Map.of("operation", "DORMANT", "label", "2026 전기 졸업", "rows", List.of(
				row(2, "grad1", "졸업 하나", null), row(3, "grad2", "다른 이름", null), row(4, "batchadm", null, null),
				row(5, "nobody9", "없음", null)));
		call(post(BATCHES + "/preview"), body)
				.andExpect(jsonPath("$.rows[0].outcome").value("MADE_DORMANT"))
				.andExpect(jsonPath("$.rows[1].outcome").value("NAME_MISMATCH"))
				.andExpect(jsonPath("$.rows[1].currentName").value("시험 계정"))
				.andExpect(jsonPath("$.rows[2].outcome").value("ADMIN"))
				.andExpect(jsonPath("$.rows[3].outcome").value("UNKNOWN"));
		String created = call(post(BATCHES), body).andExpect(status().isCreated()).andExpect(jsonPath("$.applied").value(1))
				.andReturn().getResponse().getContentAsString();

		assertThat(jdbcTemplate.queryForMap("SELECT status, dormant_reason FROM users WHERE student_no = 'grad1'"))
				.containsEntry("status", "DORMANT").containsEntry("dormant_reason", "2026 전기 졸업");
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, instanceId))
				.isIn("STOPPING", "STOPPED");
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "grad1", "password", PASSWORD)))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DORMANT"));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(gradToken)))
				.andExpect(status().is4xxClientError());

		// 기록
		Integer batchId = com.jayway.jsonpath.JsonPath.read(created, "$.id");
		call(get(BATCHES + "/" + batchId), null).andExpect(jsonPath("$.label").value("2026 전기 졸업"))
				.andExpect(jsonPath("$.items.length()").value(4))
				.andExpect(jsonPath("$.items[0].outcome").value("MADE_DORMANT"));

		// 복학: 다시 활성화
		call(post(BATCHES), Map.of("operation", "ACTIVATE", "label", "2027-1 복학", "rows", List.of(row(2, "grad1", null, null),
				row(3, "grad2", null, null)))).andExpect(jsonPath("$.applied").value(1));
		assertThat(jdbcTemplate.queryForMap("SELECT status, dormant_reason FROM users WHERE student_no = 'grad1'"))
				.containsEntry("status", "ACTIVE").containsEntry("dormant_reason", null);
		login("grad1", PASSWORD);
	}

	@Test
	@DisplayName("관리자는 한 계정을 휴면으로 바꾸고 사유를 남길 수 있다")
	void singleDormant() throws Exception {
		insertUser("one1", "RESEARCHER", "ACTIVE", false);
		mockMvc.perform(json(patch("/api/v1/admin/users/" + userId("one1")), Map.of("status", "DORMANT", "dormantReason", "휴학"))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DORMANT"))
				.andExpect(jsonPath("$.dormantReason").value("휴학"));
	}

	private ResultActions call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
			Map<String, ?> body) throws Exception {
		if (body != null) {
			request = json(request, body);
		}
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(admin)));
	}

	private static Map<String, Object> row(int row, String studentNo, String name, String password) {
		Map<String, Object> m = new HashMap<>();
		m.put("row", row);
		m.put("studentNo", studentNo);
		m.put("name", name);
		m.put("password", password);
		return m;
	}

	private static Map<String, Object> creditRow(int row, String studentNo, String name, String credits) {
		Map<String, Object> m = row(row, studentNo, name, null);
		m.put("credits", credits);
		return m;
	}

	private java.math.BigDecimal balance(String studentNo) {
		return jdbcTemplate.queryForObject("SELECT credit_balance FROM users WHERE student_no = ?", java.math.BigDecimal.class, studentNo);
	}

	private int count(String studentNo) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM users WHERE student_no = ?", Integer.class, studentNo);
	}
}
