package CAPS.CAPS_GPU_Server_Manage.captcha;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 사람 확인: 가입에는 항상, 로그인에는 최근 실패가 3번 이상일 때. 그리고 로그인을 멈춘 계정의 주인에게 알림 */
@TestPropertySource(properties = { "app.captcha.signup=true", "app.captcha.failures-before-login=3",
		"app.captcha.failures-before-login-per-ip=6", "app.captcha.max-number=500" })
class CaptchaIntegrationTest extends IntegrationTestSupport {

	@Test
	@DisplayName("가입은 맞는 답이 있어야 하고, 같은 답은 다시 쓸 수 없으며, 서명이나 수가 틀리면 거절한다")
	void signupNeedsCaptcha() throws Exception {
		Map<String, Object> body = new HashMap<>(Map.of("studentNo", "capsign1", "name", "확인 학생", "password", PASSWORD, "consent", true));
		mockMvc.perform(json(post("/api/v1/auth/signup"), body).with(ip("192.0.2.11")))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CAPTCHA_REQUIRED"));
		Map<String, Object> solved = solve();
		Map<String, Object> wrong = new HashMap<>(solved);
		wrong.put("number", ((Integer) solved.get("number")) + 1);
		body.put("captcha", wrong);
		mockMvc.perform(json(post("/api/v1/auth/signup"), body).with(ip("192.0.2.11")))
				.andExpect(jsonPath("$.code").value("CAPTCHA_INVALID"));
		body.put("captcha", solved);
		mockMvc.perform(json(post("/api/v1/auth/signup"), body).with(ip("192.0.2.11"))).andExpect(status().isCreated());
		body.put("studentNo", "capsign2");
		mockMvc.perform(json(post("/api/v1/auth/signup"), body).with(ip("192.0.2.11")))
				.andExpect(jsonPath("$.code").value("CAPTCHA_INVALID"));
	}

	@Test
	@DisplayName("로그인은 3번 틀린 뒤부터 사람 확인이 필요하고, 계속 틀려 로그인이 멈추면 계정 주인에게 알린다")
	void loginAfterFailures() throws Exception {
		insertUser("caplogin", "RESEARCHER", "ACTIVE", false);
		for (int i = 0; i < 3; i++) {
			tryLogin("caplogin", "Wrong-pass" + i).andExpect(status().isUnauthorized());
		}
		tryLogin("caplogin", PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CAPTCHA_REQUIRED"));
		// 답이 있으면 계속 시도할 수 있고, 한도(10번)에 닿으면 멈춘다
		for (int i = 3; i < 10; i++) {
			loginWith("caplogin", "Wrong-pass" + i, solve()).andExpect(status().isUnauthorized());
		}
		loginWith("caplogin", PASSWORD, solve()).andExpect(status().isTooManyRequests());
		loginWith("caplogin", PASSWORD, solve()).andExpect(status().isTooManyRequests());
		// 같은 IP의 다른 학번: IP의 실패가 IP 한도(6) 이상이므로 사람 확인이 필요하다. 한도 아래인 IP라면 필요 없다
		insertUser("capother", "RESEARCHER", "ACTIVE", false);
		tryLogin("capother", PASSWORD).andExpect(jsonPath("$.code").value("CAPTCHA_REQUIRED"));
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "capother", "password", PASSWORD)).with(ip("192.0.2.99")))
				.andExpect(status().isOk());
		// 계정 주인의 알림(이벤트)은 멈춘 동안 한 번만
		Integer paused = jdbcTemplate.queryForObject("SELECT count(*) FROM event e JOIN users u ON u.id = e.user_id "
				+ "WHERE e.type = 'SIGNIN_PAUSED' AND u.student_no = 'caplogin'", Integer.class);
		org.assertj.core.api.Assertions.assertThat(paused).isEqualTo(1);
	}

	private org.springframework.test.web.servlet.ResultActions tryLogin(String studentNo, String password) throws Exception {
		return mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", studentNo, "password", password)).with(ip("192.0.2.20")));
	}

	private org.springframework.test.web.servlet.ResultActions loginWith(String studentNo, String password, Map<String, Object> captcha)
			throws Exception {
		return mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", studentNo, "password", password, "captcha", captcha))
				.with(ip("192.0.2.20")));
	}

	/** 브라우저가 하는 일: 문제를 받아 수를 하나씩 대입한다 */
	private Map<String, Object> solve() throws Exception {
		String c = mockMvc.perform(get("/api/v1/auth/captcha")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String salt = JsonPath.read(c, "$.salt");
		String challenge = JsonPath.read(c, "$.challenge");
		int max = JsonPath.read(c, "$.maxNumber");
		MessageDigest sha = MessageDigest.getInstance("SHA-256");
		for (int n = 0; n < max; n++) {
			if (HexFormat.of().formatHex(sha.digest((salt + n).getBytes(StandardCharsets.UTF_8))).equals(challenge)) {
				Map<String, Object> solved = new HashMap<>();
				solved.put("salt", salt);
				solved.put("number", n);
				solved.put("expires", ((Number) JsonPath.read(c, "$.expires")).longValue());
				solved.put("signature", JsonPath.read(c, "$.signature"));
				return solved;
			}
		}
		throw new IllegalStateException("not solvable");
	}

	private static RequestPostProcessor ip(String address) {
		return request -> {
			request.setRemoteAddr(address);
			return request;
		};
	}
}
