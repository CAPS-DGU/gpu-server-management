package CAPS.CAPS_GPU_Server_Manage.runner;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 9단계(Runner 연동)의 껍데기를 확인한다. 다섯 API가 Runner 토큰으로만 열리고, 아직 구현하지 않았다고 답하는지다.
 * 구현이 들어오면 501을 보는 부분을 그 API의 동작을 보는 테스트로 바꾼다.
 */
class RunnerApiIntegrationTest extends IntegrationTestSupport {

	private static final String SYNC = "/internal/runner/sync";

	@Test
	@DisplayName("Runner 연동 API는 Runner 토큰이 있어야 열리고, 지금은 501로 답한다")
	void runnerTokenOpensTheShell() throws Exception {
		for (Supplier<MockHttpServletRequestBuilder> request : requests()) {
			// 토큰이 없거나 다르면 401
			mockMvc.perform(request.get())
					.andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
			mockMvc.perform(request.get().header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN + "x")))
					.andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
			mockMvc.perform(request.get().header(HttpHeaders.AUTHORIZATION, RUNNER_TOKEN))
					.andExpect(status().isUnauthorized());

			// 맞는 토큰이면 인증을 지나 껍데기에 닿는다
			mockMvc.perform(request.get().header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
					.andExpect(status().isNotImplemented())
					.andExpect(jsonPath("$.code").value("NOT_IMPLEMENTED"))
					.andExpect(jsonPath("$.message").value("아직 구현하지 않은 API입니다."));
		}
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

	/** 다섯 API의 요청. 본문이 있는 것은 명세서의 예시에서 꼭 있어야 하는 칸만 채운다 */
	private List<Supplier<MockHttpServletRequestBuilder>> requests() {
		return List.of(
				() -> get(SYNC),
				() -> json(post("/internal/runner/instances/1/status"),
						Map.of("status", "PROVISIONING", "nodeId", 1, "gpuIndex", 0, "occurredAt",
								"2026-11-17T05:00:01Z")),
				() -> json(post("/internal/runner/heartbeat"),
						Map.of("sentAt", "2026-11-17T06:20:00Z", "nodes",
								List.of(Map.of("nodeId", 1, "reachable", true)))),
				() -> json(post("/internal/runner/nodes/1/calibration"),
						Map.of("success", false, "error", "시험")),
				() -> json(post("/internal/runner/nodes/connect"),
						Map.of("machineId", "runner-shell-test", "hostname", "lab-b-gpu01", "address", "192.168.0.14",
								"gpus", List.of(Map.of("index", 0, "model", "RTX A6000", "totalMib", 49138)))));
	}
}
