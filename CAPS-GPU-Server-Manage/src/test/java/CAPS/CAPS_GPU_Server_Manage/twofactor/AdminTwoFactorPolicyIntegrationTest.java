package CAPS.CAPS_GPU_Server_Manage.twofactor;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.twofactor.service.Totp;

/** 관리자 2단계 로그인 필수 설정을 켠 서버 */
@TestPropertySource(properties = "app.auth.require-two-factor-for-admins=true")
class AdminTwoFactorPolicyIntegrationTest extends IntegrationTestSupport {

	@Test
	@DisplayName("2단계 로그인을 설정하지 않은 관리자는 설정 전까지 관리자 API를 쓸 수 없고, 설정한 뒤에는 끌 수 없다")
	void adminsMustSetUp() throws Exception {
		insertUser("tfpoladm", "ADMIN", "ACTIVE", false);
		String body = mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "tfpoladm", "password", PASSWORD)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.twoFactorSetupRequired").value(true))
				.andReturn().getResponse().getContentAsString();
		String token = JsonPath.read(body, "$.accessToken");
		call(token, get("/api/v1/admin/users")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("TWO_FACTOR_SETUP_REQUIRED"));
		call(token, get("/api/v1/users/me")).andExpect(status().isOk());
		call(token, get("/api/v1/users/me/2fa")).andExpect(jsonPath("$.required").value(true));
		String secret = JsonPath.read(call(token, post("/api/v1/users/me/2fa/setup")).andReturn().getResponse().getContentAsString(),
				"$.secret");
		mockMvc.perform(json(post("/api/v1/users/me/2fa/enable"),
				Map.of("code", Totp.code(secret, Totp.stepAt(Instant.now().getEpochSecond()))))
				.header(HttpHeaders.AUTHORIZATION, bearer(token))).andExpect(status().isOk());
		call(token, get("/api/v1/admin/users")).andExpect(status().isOk());
		mockMvc.perform(json(post("/api/v1/users/me/2fa/disable"), Map.of("password", PASSWORD))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TWO_FACTOR_REQUIRED"));
		// 학생은 필수가 아니다
		insertUser("tfpolstu", "STUDENT", "ACTIVE", false);
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "tfpolstu", "password", PASSWORD)))
				.andExpect(jsonPath("$.twoFactorSetupRequired").doesNotExist());
	}

	private org.springframework.test.web.servlet.ResultActions call(String token,
			org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) throws Exception {
		return mockMvc.perform(builder.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}
}
