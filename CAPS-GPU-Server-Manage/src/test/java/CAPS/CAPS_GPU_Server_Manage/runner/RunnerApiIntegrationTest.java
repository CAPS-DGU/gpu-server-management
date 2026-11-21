package CAPS.CAPS_GPU_Server_Manage.runner;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import CAPS.CAPS_GPU_Server_Manage.runner.controller.RunnerReportController;
import CAPS.CAPS_GPU_Server_Manage.runner.controller.RunnerSyncController;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * Runner 연동 API(/internal/runner/**)의 인증을 확인한다. Runner 토큰으로만 열리고, 사용자의 액세스 토큰과는 서로 통하지 않는다.
 * API마다 무엇을 답하는지는 여기서 보지 않는다. 그 동작의 테스트는 9단계의 구현과 함께 더한다.
 */
class RunnerApiIntegrationTest extends IntegrationTestSupport {

	private static final String SYNC = "/internal/runner/sync";
	private static final String HEARTBEAT = "/internal/runner/heartbeat";

	@Test
	@DisplayName("Runner 연동 API는 토큰이 없거나 다르면 401이고, 맞는 Runner 토큰이면 인증을 지나 컨트롤러에 닿는다")
	void runnerTokenOpensTheApi() throws Exception {
		mockMvc.perform(get(SYNC))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get(SYNC).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN + "x")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

		// 맞는 토큰이면 컨트롤러까지 간다. 거기서 무엇을 답하는지는 API마다의 일이라 보지 않는다
		mockMvc.perform(get(SYNC).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(handler().handlerType(RunnerSyncController.class));
		// 보고는 POST로 온다. 본문이 맞는지와 관계없이 인증은 지난다
		mockMvc.perform(json(post(HEARTBEAT), Map.of()).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(handler().handlerType(RunnerReportController.class));
	}

	@Test
	@DisplayName("사용자의 액세스 토큰으로는 Runner 연동 API를 부를 수 없고, Runner 토큰은 다른 경로를 열지 않는다")
	void tokensDoNotCross() throws Exception {
		insertUser("runneradm1", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("runneradm1", PASSWORD));

		// 관리자의 액세스 토큰도 Runner 토큰이 아니다
		mockMvc.perform(get(SYNC).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

		// Runner 토큰으로 사용자 API는 열리지 않고, 그 밖의 내부 경로는 전처럼 막혀 있다
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/internal/access/resolve").header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isUnauthorized());
	}
}
