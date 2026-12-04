package CAPS.CAPS_GPU_Server_Manage.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * SSH 게이트웨이의 접속 경로 조회. 게이트웨이 토큰으로만 호출할 수 있고, 실행 중이고 터널 포트가 정해진 인스턴스만 나온다.
 */
class GatewayIntegrationTest extends IntegrationTestSupport {

	private static final String ROUTES = "/internal/gateway/routes";
	private static final String KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJRM3Xd0OJ4BZsSlsX6R2YYs3uSjaxgbUqtQhlKi4B4z me@laptop";

	@Test
	@DisplayName("게이트웨이 토큰으로만 조회할 수 있고, 실행 중인 인스턴스의 접속 이름, 터널 포트, 소유자의 키가 나온다")
	void routesOfRunningInstances() throws Exception {
		insertUser("gwuser1", "RESEARCHER", "ACTIVE", false);
		int userId = userId("gwuser1");
		jdbcTemplate.update("INSERT INTO ssh_key (user_id, name, public_key, fingerprint) VALUES (?, '노트북', ?, 'SHA256:gw1')",
				userId, KEY);
		int tierId = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb) VALUES ('gw.small', 1024, 10) "
				+ "RETURNING id", Integer.class);
		int imageId = jdbcTemplate.queryForObject(
				"INSERT INTO image (name, kind, reference) VALUES ('gw 시험', 'RUNTIME', 'registry.test.example/gw:1') RETURNING id",
				Integer.class);
		insertInstance(userId, tierId, imageId, "gwuser1", "RUNNING", 23001);
		insertInstance(userId, tierId, imageId, "gwuser1-old", "STOPPED", 23002);
		insertInstance(userId, tierId, imageId, "gwuser1-wait", "REQUESTED", null);

		mockMvc.perform(get(ROUTES)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(ROUTES).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isUnauthorized());
		String body = mockMvc.perform(get(ROUTES).header(HttpHeaders.AUTHORIZATION, bearer(GATEWAY_TOKEN)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		List<Map<String, Object>> mine = JsonPath.read(body, "$.routes[?(@.sshUsername =~ /gwuser1.*/)]");
		assertThat(mine).hasSize(1);
		assertThat(mine.get(0)).containsEntry("sshUsername", "gwuser1").containsEntry("tunnelPort", 23001)
				.containsEntry("authorizedKeys", List.of(KEY));

		// 사용 기간이 끝난 키는 내주지 않는다
		jdbcTemplate.update("UPDATE ssh_key SET expires_at = now() - INTERVAL '1 second' WHERE user_id = ?", userId);
		body = mockMvc.perform(get(ROUTES).header(HttpHeaders.AUTHORIZATION, bearer(GATEWAY_TOKEN)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		mine = JsonPath.read(body, "$.routes[?(@.sshUsername =~ /gwuser1.*/)]");
		assertThat(mine.get(0)).containsEntry("authorizedKeys", List.of());

		// 게이트웨이 토큰으로 다른 내부 경로나 사용자 API를 호출할 수 없다
		mockMvc.perform(get("/internal/runner/sync").header(HttpHeaders.AUTHORIZATION, bearer(GATEWAY_TOKEN)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(GATEWAY_TOKEN)))
				.andExpect(status().isUnauthorized());
	}

	private void insertInstance(int userId, int tierId, int imageId, String sshUsername, String status, Integer tunnelPort) {
		jdbcTemplate.update("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, usable_mib, credit_per_hour, "
				+ "disk_quota_gb, image_reference, tunnel_port, started_at) VALUES (?, ?, ?, ?, ?, 1024, 1, 10, 'registry.test.example/gw:1', ?, now())",
				userId, tierId, imageId, sshUsername, status, tunnelPort);
	}
}
