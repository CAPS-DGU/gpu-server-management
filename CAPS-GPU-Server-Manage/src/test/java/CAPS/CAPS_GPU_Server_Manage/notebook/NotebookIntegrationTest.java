package CAPS.CAPS_GPU_Server_Manage.notebook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 브라우저에서 여는 JupyterLab: 소유자만 일회용 입장권을 받고, 노트북 호스트의 프록시는 입장권으로 인스턴스 경로의 쿠키를 받은 뒤
 * 쿠키로 요청마다 허락받는다. 허락하면 보낼 곳(노트북 터널)과 Jupyter 토큰을 헤더로 받는다.
 */
class NotebookIntegrationTest extends IntegrationTestSupport {

	private static final String AUTH = "/internal/gateway/notebook-auth";

	@Test
	@DisplayName("노트북을 켠 서버는 화면 설정에 notebooksEnabled를 알린다(SSH 키 없이도 인스턴스를 쓸 수 있다)")
	void configTellsTheConsoleNotebooksAreOn() throws Exception {
		insertUser("nbcfg", "STUDENT", "ACTIVE", false);
		String token = accessToken(login("nbcfg", PASSWORD));
		mockMvc.perform(get("/api/v1/config").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.notebooksEnabled").value(true));
	}

	@Test
	@DisplayName("입장권은 소유자만 받고 한 번만 쓰며, 쿠키는 그 인스턴스 경로에서만 통하고 실행이 끝나면 거절된다")
	void ticketCookieAndAuthorization() throws Exception {
		insertUser("nbuser1", "RESEARCHER", "ACTIVE", false);
		insertUser("nbuser2", "RESEARCHER", "ACTIVE", false);
		int owner = userId("nbuser1");
		int other = userId("nbuser2");
		int tierId = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb) VALUES ('nb.small', 1024, 10) "
				+ "RETURNING id", Integer.class);
		int imageId = jdbcTemplate.queryForObject(
				"INSERT INTO image (name, kind, reference) VALUES ('nb 시험', 'RUNTIME', 'registry.test.example/nb:1') RETURNING id",
				Integer.class);
		long running = insertInstance(owner, tierId, imageId, "nbuser1", "RUNNING", 24001, 34001, "jt-running");
		long second = insertInstance(owner, tierId, imageId, "nbuser1-b", "RUNNING", 24002, 34002, "jt-second");
		long stopped = insertInstance(owner, tierId, imageId, "nbuser1-old", "STOPPED", null, null, "jt-old");
		long noNotebook = insertInstance(owner, tierId, imageId, "nbuser1-ssh", "RUNNING", 24003, null, "jt-ssh");
		String ownerToken = accessToken(login("nbuser1", PASSWORD));
		String otherToken = accessToken(login("nbuser2", PASSWORD));

		// 입장권: 소유자만, 실행 중이고 노트북이 있는 인스턴스만
		String url = JsonPath.read(open(ownerToken, running).andExpect(status().isOk())
				.andExpect(jsonPath("$.expiresAt").exists())
				.andReturn().getResponse().getContentAsString(), "$.url");
		assertThat(url).startsWith("https://" + NOTEBOOK_HOST + "/i/" + running + "/?ticket=");
		open(otherToken, running).andExpect(status().isNotFound());
		open(ownerToken, stopped).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTEBOOK_UNAVAILABLE"));
		open(ownerToken, noNotebook).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTEBOOK_UNAVAILABLE"));
		String ticket = url.substring(url.indexOf("ticket=") + "ticket=".length());

		// 프록시만 부를 수 있다
		mockMvc.perform(get(AUTH).header("X-Forwarded-Uri", "/i/" + running + "/?ticket=" + ticket))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get(AUTH).header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))
				.header("X-Forwarded-Uri", "/i/" + running + "/?ticket=" + ticket))
				.andExpect(status().isUnauthorized());

		// 다른 인스턴스 경로에 쓴 입장권은 거절되고, 그 입장권은 소비된다
		String wrongPathUrl = JsonPath.read(open(ownerToken, running).andReturn().getResponse().getContentAsString(), "$.url");
		String wrongPathTicket = wrongPathUrl.substring(wrongPathUrl.indexOf("ticket=") + "ticket=".length());
		auth("/i/" + second + "/?ticket=" + wrongPathTicket, null)
				.andExpect(status().isFound())
				.andExpect(header().string(HttpHeaders.LOCATION, "https://gpu.test.example/instances/" + second));

		// 입장: 이 인스턴스 경로의 쿠키와 JupyterLab으로 보내기
		MvcResult login = auth("/i/" + running + "/?ticket=" + ticket, null)
				.andExpect(status().isFound())
				.andExpect(header().string(HttpHeaders.LOCATION, "/i/" + running + "/lab"))
				.andReturn();
		String setCookie = login.getResponse().getHeader(HttpHeaders.SET_COOKIE);
		assertThat(setCookie).startsWith("nb_s=").contains("Path=/i/" + running + "/").contains("HttpOnly").contains("Secure")
				.contains("SameSite=Lax");
		String cookie = setCookie.substring(0, setCookie.indexOf(';'));
		// 같은 입장권은 다시 쓸 수 없다
		auth("/i/" + running + "/?ticket=" + ticket, null)
				.andExpect(status().isFound())
				.andExpect(header().string(HttpHeaders.LOCATION, "https://gpu.test.example/instances/" + running));

		// 쿠키로 허락: 보낼 곳과 토큰
		auth("/i/" + running + "/api/kernels", cookie)
				.andExpect(status().isOk())
				.andExpect(header().string("X-Nb-Upstream", "127.0.0.1:34001"))
				.andExpect(header().string("X-Nb-Token", "jt-running"));
		// 같은 쿠키라도 다른 인스턴스 경로, 경로가 아닌 곳, 쿠키 없음은 거절
		auth("/i/" + second + "/lab", cookie).andExpect(status().isFound());
		auth("/lab", cookie).andExpect(status().isFound())
				.andExpect(header().string(HttpHeaders.LOCATION, "https://gpu.test.example/instances"));
		auth("/i/" + running + "/lab", null).andExpect(status().isFound());
		auth("/i/" + running + "/lab", "nb_s=forged").andExpect(status().isFound());

		// TensorBoard로 가는 입장권: 입장한 뒤 proxy/6006/으로 보낸다
		String tbUrl = JsonPath.read(mockMvc.perform(post("/api/v1/instances/" + running + "/notebook").param("target", "tensorboard")
				.header(HttpHeaders.AUTHORIZATION, bearer(ownerToken))).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(), "$.url");
		assertThat(tbUrl).endsWith("&target=tensorboard");
		auth("/i/" + running + "/" + tbUrl.substring(tbUrl.indexOf('?')), null)
				.andExpect(status().isFound())
				.andExpect(header().string(HttpHeaders.LOCATION, "/i/" + running + "/proxy/6006/"));

		// 인스턴스가 끝나면 쿠키도 통하지 않는다
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", running);
		auth("/i/" + running + "/lab", cookie).andExpect(status().isFound());
	}

	private ResultActions open(String accessToken, long instanceId) throws Exception {
		return mockMvc.perform(post("/api/v1/instances/" + instanceId + "/notebook")
				.header(HttpHeaders.AUTHORIZATION, bearer(accessToken)));
	}

	private ResultActions auth(String forwardedUri, String cookie) throws Exception {
		var request = get(AUTH).header(HttpHeaders.AUTHORIZATION, bearer(GATEWAY_TOKEN)).header("X-Forwarded-Uri", forwardedUri);
		if (cookie != null) {
			request.header(HttpHeaders.COOKIE, cookie);
		}
		return mockMvc.perform(request);
	}

	private long insertInstance(int userId, int tierId, int imageId, String sshUsername, String status, Integer tunnelPort,
			Integer notebookTunnelPort, String jupyterToken) {
		return jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, usable_mib, "
				+ "credit_per_hour, disk_quota_gb, image_reference, tunnel_port, notebook_tunnel_port, jupyter_token, started_at, ended_at) "
				+ "VALUES (?, ?, ?, ?, ?, 1024, 1, 10, 'registry.test.example/nb:1', ?, ?, ?, now(), "
				+ "CASE WHEN ? = 'STOPPED' THEN now() END) RETURNING id",
				Long.class, userId, tierId, imageId, sshUsername, status, tunnelPort, notebookTunnelPort, jupyterToken, status);
	}
}
