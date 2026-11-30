package CAPS.CAPS_GPU_Server_Manage.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;

class AccessPeriodIntegrationTest extends IntegrationTestSupport {

	private static final String USERS = "/api/v1/admin/users";

	@Autowired
	private AccessPeriodJob job;

	private static LocalDate today() {
		return LocalDate.now(UserService.SEOUL);
	}

	@Test
	@DisplayName("이용 기간이 지난 계정은 로그인과 API 호출이 ACCESS_ENDED로 거절되고, 기간을 늘리면 바로 다시 쓸 수 있다")
	void endedAccountsAreRefusedUntilExtended() throws Exception {
		insertUser("accadmin", "ADMIN", "ACTIVE", false);
		insertUser("accuser", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("accadmin", PASSWORD));
		String user = accessToken(login("accuser", PASSWORD));
		int id = userId("accuser");

		// 오늘 끝나는 계정은 오늘까지 쓸 수 있다
		call(admin, patch(USERS + "/" + id), "{\"accessUntil\": \"" + today() + "\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessUntil").value(today().toString()));
		call(user, get("/api/v1/users/me")).andExpect(status().isOk())
				.andExpect(jsonPath("$.accessUntil").value(today().toString()));

		// 어제 끝났으면 이미 받은 토큰도, 새 로그인도 거절
		call(admin, patch(USERS + "/" + id), "{\"accessUntil\": \"" + today().minusDays(1) + "\"}").andExpect(status().isOk());
		call(user, get("/api/v1/users/me")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_ENDED"));
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "accuser", "password", PASSWORD)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_ENDED"));

		// 기간을 없애면(null) 바로 다시 로그인된다
		call(admin, patch(USERS + "/" + id), "{\"accessUntil\": null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessUntil").doesNotExist());
		login("accuser", PASSWORD);
		// 곧 끝나는 계정만 찾기: 30일 뒤에 끝나는 계정은 14일 조건에 없고 31일 조건에 있다
		call(admin, patch(USERS + "/" + id), "{\"accessUntil\": \"" + today().plusDays(30) + "\"}").andExpect(status().isOk());
		call(admin, get(USERS).param("accessEndsBy", today().plusDays(14).toString()).param("q", "accuser"))
				.andExpect(jsonPath("$.totalElements").value(0));
		call(admin, get(USERS).param("accessEndsBy", today().plusDays(31).toString()).param("q", "accuser"))
				.andExpect(jsonPath("$.totalElements").value(1));
		// 아직 끝나지 않은 것만: 오늘 이후로 한정하면 30일 뒤 계정은 나오고, 내일 이후로 31일 뒤까지 해도 나온다
		call(admin, get(USERS).param("accessEndsFrom", today().toString()).param("accessEndsBy", today().plusDays(31).toString())
				.param("q", "accuser"))
				.andExpect(jsonPath("$.totalElements").value(1));
		call(admin, get(USERS).param("accessEndsFrom", today().plusDays(31).toString()).param("q", "accuser"))
				.andExpect(jsonPath("$.totalElements").value(0));
		// 관리자는 자기 계정의 이용 기한을 지난 날로 정할 수 없다(스스로 막히지 않게)
		call(admin, patch(USERS + "/" + userId("accadmin")), "{\"accessUntil\": \"" + today().minusDays(1) + "\"}")
				.andExpect(status().isForbidden());
		// 다른 필드만 바꾸면 기간은 그대로
		call(admin, patch(USERS + "/" + id), "{\"accessUntil\": \"" + today().plusDays(30) + "\"}").andExpect(status().isOk());
		call(admin, patch(USERS + "/" + id), "{\"name\": \"이름 바꿈\"}")
				.andExpect(jsonPath("$.accessUntil").value(today().plusDays(30).toString()));
	}

	@Test
	@DisplayName("명단에 정한 이용 기간은 그 명단으로 승인한 계정에 복사된다")
	void rosterCarriesTheAccessPeriod() throws Exception {
		insertUser("accadmin2", "ADMIN", "ACTIVE", false);
		insertUser("2027990777", "STUDENT", "PENDING", false);
		String admin = accessToken(login("accadmin2", PASSWORD));
		LocalDate end = today().plusMonths(3);
		int roster = JsonPath.read(call(admin, post("/api/v1/admin/rosters"), """
				{"name": "acc 수업", "role": "STUDENT", "accessUntil": "%s", "entries": [{"studentNo": "2027990777"}]}"""
				.formatted(end))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.accessUntil").value(end.toString()))
				.andReturn().getResponse().getContentAsString(), "$.id");
		call(admin, post("/api/v1/admin/rosters/" + roster + "/approve-waiting")).andExpect(status().isOk());
		call(admin, get(USERS).param("q", "2027990777"))
				.andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
				.andExpect(jsonPath("$.content[0].accessUntil").value(end.toString()));
	}

	@Test
	@DisplayName("작업은 14일·3일 전에 한 번씩 알리고, 끝난 계정의 실행 중인 인스턴스를 멈춘다")
	void jobNotifiesAndStops() throws Exception {
		insertUser("accadmin3", "ADMIN", "ACTIVE", false);
		insertUser("accsoon", "RESEARCHER", "ACTIVE", false);
		insertUser("accgone", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("accadmin3", PASSWORD));
		jdbcTemplate.update("UPDATE users SET access_until = ? WHERE student_no = 'accsoon'", today().plusDays(10));
		jdbcTemplate.update("UPDATE users SET access_until = ? WHERE student_no = 'accgone'", today().minusDays(1));

		int nodeId = insertNode("acc-node", "ACTIVE", null, 8);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 카드 (acc)", 8191, 160, 64), 0, 7784);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES ('acc 시험', 'RUNTIME', 'registry.test.example/acc:1') RETURNING id", Integer.class);
		int tier = JsonPath.read(call(admin, post("/api/v1/admin/tiers"),
				"{\"name\": \"acc.small\", \"usableMib\": 1664, \"diskQuotaGb\": 100, \"creditPerHour\": 1, \"gpuId\": %d, \"slots\": 4}"
						.formatted(gpuId)).andReturn().getResponse().getContentAsString(), "$.id");
		int running = jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, "
				+ "status, usable_mib, vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) "
				+ "VALUES (?, ?, ?, ?, 'run', 'accgone-run', 'RUNNING', 1664, 1824, 1, 100, 'registry.test.example/acc:1', now()) "
				+ "RETURNING id", Integer.class, userId("accgone"), tier, imageId, gpuId);

		// 작업이 멈추기 전이라도 끝난 계정의 SSH 경로는 게이트웨이에 내주지 않는다
		jdbcTemplate.update("UPDATE instance SET tunnel_port = 31999 WHERE id = ?", running);
		String routes = mockMvc.perform(get("/internal/gateway/routes").header(HttpHeaders.AUTHORIZATION, bearer(GATEWAY_TOKEN)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(routes).doesNotContain("accgone-run");

		job.run();
		job.run();
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'ACCESS_ENDING' AND user_id = ?",
				Integer.class, userId("accsoon"))).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT payload->>'daysLeft' FROM event WHERE type = 'ACCESS_ENDING' AND user_id = ?",
				String.class, userId("accsoon"))).isEqualTo("10");
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, running)).isEqualTo("STOPPING");
		assertThat(jdbcTemplate.queryForObject("SELECT end_reason FROM instance WHERE id = ?", String.class, running)).isEqualTo("ADMIN_STOP");
		assertThat(jdbcTemplate.queryForObject("SELECT end_message FROM instance WHERE id = ?", String.class, running))
				.contains("이용 기간");

		// 3일 전 단계는 따로 한 번 더 알린다
		jdbcTemplate.update("UPDATE users SET access_until = ? WHERE student_no = 'accsoon'", today().plusDays(2));
		job.run();
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'ACCESS_ENDING' AND user_id = ?",
				Integer.class, userId("accsoon"))).isEqualTo(2);
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
