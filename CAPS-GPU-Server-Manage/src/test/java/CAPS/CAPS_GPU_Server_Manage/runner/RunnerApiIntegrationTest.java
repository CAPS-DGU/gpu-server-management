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
 * Runner 연동 API(/internal/runner/**)의 인증을 확인한다. Runner 토큰으로만 호출할 수 있고, Runner 토큰과 사용자의 액세스 토큰은 서로를 대신할 수 없다.
 * API별 응답 내용은 여기서 확인하지 않는다. API별 테스트는 Runner 연동 API를 구현할 때 추가한다.
 */
class RunnerApiIntegrationTest extends IntegrationTestSupport {

	private static final String SYNC = "/internal/runner/sync";
	private static final String HEARTBEAT = "/internal/runner/heartbeat";

	@Test
	@DisplayName("Runner 연동 API는 토큰이 없거나 다르면 401을 반환하고, Runner 토큰이 맞으면 요청이 인증을 통과해 컨트롤러까지 전달된다")
	void runnerTokenOpensTheApi() throws Exception {
		mockMvc.perform(get(SYNC))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get(SYNC).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN + "x")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

		// 토큰이 맞으면 요청이 컨트롤러까지 전달된다. 응답 내용은 API마다 다르므로 여기서는 확인하지 않는다
		mockMvc.perform(get(SYNC).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(handler().handlerType(RunnerSyncController.class));
		// 보고는 POST로 온다. 본문이 올바른지와 관계없이 인증은 통과한다
		mockMvc.perform(json(post(HEARTBEAT), Map.of()).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(handler().handlerType(RunnerReportController.class));
	}

	@Test
	@DisplayName("사용자의 액세스 토큰으로는 Runner 연동 API를 호출할 수 없고, Runner 토큰으로는 다른 경로를 호출할 수 없다")
	void tokensDoNotCross() throws Exception {
		insertUser("runneradm1", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("runneradm1", PASSWORD));

		// 관리자의 액세스 토큰도 Runner 토큰이 아니다
		mockMvc.perform(get(SYNC).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

		// Runner 토큰으로 사용자 API는 호출할 수 없고, /internal/runner 밖의 내부 경로는 차단되어 있다
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/internal/access/resolve").header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isUnauthorized());
	}
}
