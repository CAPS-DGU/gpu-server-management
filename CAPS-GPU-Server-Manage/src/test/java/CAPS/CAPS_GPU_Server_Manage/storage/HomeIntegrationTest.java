package CAPS.CAPS_GPU_Server_Manage.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;

/**
 * 사용자 홈: 삭제 요청, Runner의 삭제 보고, 같은 이름으로 다시 만들 때 이어받기, 보존 기간.
 * 인스턴스는 SQL로 넣고 홈은 HomeService로 준비한다(인스턴스 생성 API의 홈 준비는 RunnerFlowIntegrationTest가 확인한다).
 */
class HomeIntegrationTest extends IntegrationTestSupport {

	@Autowired
	private HomeService homeService;

	@Autowired
	private UserRepository userRepository;

	@Test
	@DisplayName("쓰는 인스턴스가 없는 홈은 지울 수 있고, Runner가 지웠다고 알리면 목록에서 빠진다. 다시 만들면 빈 홈으로 시작한다")
	void deleteAndReuse() throws Exception {
		insertUser("homeuser1", "RESEARCHER", "ACTIVE", false);
		insertUser("homeadmin1", "ADMIN", "ACTIVE", false);
		String user = accessToken(login("homeuser1", PASSWORD));
		String admin = accessToken(login("homeadmin1", PASSWORD));
		long userId = userId("homeuser1");
		homeService.prepareFor(userRepository.findById(userId).orElseThrow(), "homeuser1-a", 20);
		homeService.prepareFor(userRepository.findById(userId).orElseThrow(), "homeuser1-a", 10);
		String nodeToken = connectNode("home-machine-1");

		mockMvc.perform(get("/api/v1/users/me/homes").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$[0].name").value("homeuser1-a"))
				// 크기는 줄지 않는다
				.andExpect(jsonPath("$[0].sizeGb").value(20))
				.andExpect(jsonPath("$[0].inUse").value(false))
				.andExpect(jsonPath("$[0].expiresAt").exists());
		// 다른 사용자의 홈은 없는 것과 같다
		insertUser("homeuser2", "RESEARCHER", "ACTIVE", false);
		String other = accessToken(login("homeuser2", PASSWORD));
		mockMvc.perform(delete("/api/v1/users/me/homes/homeuser1-a").header(HttpHeaders.AUTHORIZATION, bearer(other)))
				.andExpect(status().isNotFound());

		mockMvc.perform(delete("/api/v1/users/me/homes/homeuser1-a").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.deleteRequestedAt").exists());
		mockMvc.perform(get("/internal/runner/sync").header(HttpHeaders.AUTHORIZATION, bearer(nodeToken)))
				.andExpect(jsonPath("$.homesToDelete", hasItem("homeuser1-a")));
		mockMvc.perform(post("/internal/runner/homes/homeuser1-a/deleted").header(HttpHeaders.AUTHORIZATION, bearer(nodeToken)))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/internal/runner/sync").header(HttpHeaders.AUTHORIZATION, bearer(nodeToken)))
				.andExpect(jsonPath("$.homesToDelete", not(hasItem("homeuser1-a"))));
		mockMvc.perform(get("/api/v1/admin/homes").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$[?(@.name == 'homeuser1-a')]").isEmpty());

		// 같은 이름으로 다시 만들면 빈 홈(새 크기)으로 다시 쓴다
		homeService.prepareFor(userRepository.findById(userId).orElseThrow(), "homeuser1-a", 10);
		String admins = mockMvc.perform(get("/api/v1/admin/homes").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andReturn().getResponse().getContentAsString();
		List<Map<String, Object>> rows = JsonPath.read(admins, "$[?(@.name == 'homeuser1-a')]");
		assertThat(rows).hasSize(1);
		assertThat(rows.get(0)).containsEntry("sizeGb", 10).containsEntry("deleteRequestedAt", null);
		assertThat(JsonPath.<String>read(rows.get(0), "$.owner.studentNo")).isEqualTo("homeuser1");
	}

	@Test
	@DisplayName("보존 기간이 지난 홈은 삭제 요청이 되고, 실행 중인 인스턴스가 쓰는 홈은 지울 수 없다")
	void retentionAndInUse() throws Exception {
		insertUser("homeuser3", "RESEARCHER", "ACTIVE", false);
		String user = accessToken(login("homeuser3", PASSWORD));
		long userId = userId("homeuser3");
		homeService.prepareFor(userRepository.findById(userId).orElseThrow(), "homeuser3", 20);
		homeService.prepareFor(userRepository.findById(userId).orElseThrow(), "homeuser3-busy", 20);
		jdbcTemplate.update("UPDATE home_volume SET last_used_at = now() - interval '200 days' WHERE user_id = ?", userId);
		int tierId = jdbcTemplate.queryForObject(
				"INSERT INTO tier (name, usable_mib, disk_quota_gb) VALUES ('home.t', 1024, 10) RETURNING id", Integer.class);
		int imageId = jdbcTemplate.queryForObject(
				"INSERT INTO image (name, kind, reference) VALUES ('home 시험', 'RUNTIME', 'r/x:1') RETURNING id", Integer.class);
		jdbcTemplate.update("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, usable_mib, credit_per_hour, "
				+ "disk_quota_gb, image_reference) VALUES (?, ?, ?, 'homeuser3-busy', 'RUNNING', 1024, 1, 10, 'r/x:1')",
				userId, tierId, imageId);

		homeService.expire();

		String body = mockMvc.perform(get("/api/v1/users/me/homes").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andReturn().getResponse().getContentAsString();
		assertThat(JsonPath.<List<Object>>read(body, "$[?(@.name == 'homeuser3')].deleteRequestedAt").get(0)).isNotNull();
		assertThat(JsonPath.<List<Object>>read(body, "$[?(@.name == 'homeuser3-busy')].deleteRequestedAt").get(0)).isNull();
		assertThat(JsonPath.<List<Boolean>>read(body, "$[?(@.name == 'homeuser3-busy')].inUse").get(0)).isTrue();
		mockMvc.perform(delete("/api/v1/users/me/homes/homeuser3-busy").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("HOME_IN_USE"));
	}

	private String connectNode(String machineId) throws Exception {
		String body = mockMvc.perform(json(post("/internal/runner/nodes/connect"), Map.of("machineId", machineId,
				"hostname", machineId, "address", "192.168.0.30", "gpus", List.of()))
				.header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.nodeToken");
	}
}
