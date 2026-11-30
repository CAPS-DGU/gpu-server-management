package CAPS.CAPS_GPU_Server_Manage.captcha;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 사람 확인을 끄면(provider=OFF) 가입 설정이 켜져 있어도, 로그인을 여러 번 틀려도 묻지 않는다 */
@TestPropertySource(properties = { "app.captcha.provider=OFF", "app.captcha.signup=true", "app.captcha.failures-before-login=1" })
class CaptchaOffIntegrationTest extends IntegrationTestSupport {

	@Test
	@DisplayName("OFF면 가입과 로그인에 사람 확인이 필요 없다")
	void offSkipsCaptcha() throws Exception {
		mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", "capoff1", "name", "끄기 학생", "password", PASSWORD, "consent", true)))
				.andExpect(status().isCreated());
		insertUser("capoff2", "RESEARCHER", "ACTIVE", false);
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "capoff2", "password", "Wrong-pass1")))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "capoff2", "password", PASSWORD)))
				.andExpect(status().isOk());
	}
}
