package CAPS.CAPS_GPU_Server_Manage.twofactor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.twofactor.service.Totp;

/** 2단계 로그인: 켜기, 로그인 2단계, 재사용 방지, 복구 코드, 시도 제한, 끄기, 관리자 초기화 */
class TwoFactorIntegrationTest extends IntegrationTestSupport {

	@Test
	@DisplayName("켜면 로그인에 코드가 필요하고, 같은 코드나 복구 코드는 다시 쓸 수 없으며, 5번 틀리면 처음부터 다시 로그인한다")
	void twoStepSignIn() throws Exception {
		insertUser("tfuser1", "RESEARCHER", "ACTIVE", false);
		insertUser("tfadmin1", "ADMIN", "ACTIVE", false);
		String token = accessToken(login("tfuser1", PASSWORD));

		me(token, get("/api/v1/users/me/2fa")).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.required").value(false));
		String setup = me(token, post("/api/v1/users/me/2fa/setup")).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		String secret = JsonPath.read(setup, "$.secret");
		assertThat((String) JsonPath.read(setup, "$.otpauthUri")).startsWith("otpauth://totp/DGU%20GPU%20Cloud%3Atfuser1?secret=" + secret);
		long now = Totp.stepAt(Instant.now().getEpochSecond());
		me(token, json(post("/api/v1/users/me/2fa/enable"), Map.of("code", wrong(secret, now))))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TWO_FACTOR_CODE_INVALID"));
		String codes = me(token, json(post("/api/v1/users/me/2fa/enable"), Map.of("code", Totp.code(secret, now))))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		List<String> recovery = JsonPath.read(codes, "$.codes");
		assertThat(recovery).hasSize(10).allMatch(c -> c.matches("[a-z2-9]{4}-[a-z2-9]{4}"));
		me(token, get("/api/v1/users/me/2fa")).andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.recoveryCodesLeft").value(10));

		// 비밀번호 단계: 토큰과 쿠키 없이 challenge만
		MvcResult first = passwordStep("tfuser1");
		assertThat(first.getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
		String challenge = JsonPath.read(first.getResponse().getContentAsString(), "$.twoFactorChallenge");
		assertThat(first.getResponse().getContentAsString()).doesNotContain("accessToken");
		// 켤 때 쓴 코드(같은 시간 칸)는 다시 쓸 수 없다, 다음 칸의 코드는 된다
		secondStep(challenge, Totp.code(secret, now)).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("TWO_FACTOR_CODE_INVALID"));
		MvcResult ok = secondStep(challenge, Totp.code(secret, now + 1)).andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").isNotEmpty()).andReturn();
		assertThat(ok.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("refresh_token");
		// 끝난 challenge는 다시 못 쓴다
		secondStep(challenge, Totp.code(secret, now + 1)).andExpect(jsonPath("$.code").value("TWO_FACTOR_CHALLENGE_EXPIRED"));

		// 복구 코드는 한 번씩
		String c2 = JsonPath.read(passwordStep("tfuser1").getResponse().getContentAsString(), "$.twoFactorChallenge");
		secondStep(c2, recovery.get(0).toUpperCase()).andExpect(status().isOk());
		String c3 = JsonPath.read(passwordStep("tfuser1").getResponse().getContentAsString(), "$.twoFactorChallenge");
		secondStep(c3, recovery.get(0)).andExpect(jsonPath("$.code").value("TWO_FACTOR_CODE_INVALID"));
		// 5번까지 받고 그다음은 처음부터
		for (int i = 0; i < 4; i++) {
			secondStep(c3, "000000").andExpect(status().isBadRequest());
		}
		secondStep(c3, recovery.get(1)).andExpect(jsonPath("$.code").value("TWO_FACTOR_CHALLENGE_EXPIRED"));

		// 끄기: 비밀번호 확인
		me(token, json(post("/api/v1/users/me/2fa/disable"), Map.of("password", "wrong-Pass999")))
				.andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));
		me(token, json(post("/api/v1/users/me/2fa/disable"), Map.of("password", PASSWORD))).andExpect(status().isNoContent());
		assertThat(passwordStep("tfuser1").getResponse().getContentAsString()).contains("accessToken");

		// 관리자 초기화: 다시 켠 사용자의 2단계 로그인을 끈다
		String setup2 = me(token, post("/api/v1/users/me/2fa/setup")).andReturn().getResponse().getContentAsString();
		String secret2 = JsonPath.read(setup2, "$.secret");
		me(token, json(post("/api/v1/users/me/2fa/enable"), Map.of("code", Totp.code(secret2, Totp.stepAt(Instant.now().getEpochSecond())))))
				.andExpect(status().isOk());
		String admin = accessToken(login("tfadmin1", PASSWORD));
		me(token, post("/api/v1/admin/users/" + userId("tfuser1") + "/2fa/reset")).andExpect(status().isForbidden());
		me(admin, post("/api/v1/admin/users/" + userId("tfuser1") + "/2fa/reset")).andExpect(status().isNoContent());
		me(token, get("/api/v1/users/me/2fa")).andExpect(jsonPath("$.enabled").value(false));
	}

	@Test
	@DisplayName("challenge를 새로 받아도 사용자별로 10번 틀리면 15분 동안 2단계 로그인을 멈추고 계정 주인에게 알린다")
	void codeGuessingIsCappedPerUser() throws Exception {
		insertUser("tfuser9", "RESEARCHER", "ACTIVE", false);
		String token = accessToken(login("tfuser9", PASSWORD));
		String secret = JsonPath.read(me(token, post("/api/v1/users/me/2fa/setup")).andReturn().getResponse().getContentAsString(), "$.secret");
		long now = Totp.stepAt(Instant.now().getEpochSecond());
		me(token, json(post("/api/v1/users/me/2fa/enable"), Map.of("code", Totp.code(secret, now)))).andExpect(status().isOk());

		// 비밀번호를 아는 사람이 challenge를 두 번 받아 5번씩 틀린다
		for (int round = 0; round < 2; round++) {
			String challenge = JsonPath.read(passwordStep("tfuser9").getResponse().getContentAsString(), "$.twoFactorChallenge");
			for (int i = 0; i < 5; i++) {
				secondStep(challenge, wrong(secret, now)).andExpect(jsonPath("$.code").value("TWO_FACTOR_CODE_INVALID"));
			}
		}
		// 세 번째 challenge는 받지 못한다(맞는 비밀번호여도)
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "tfuser9", "password", PASSWORD)))
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'SIGNIN_PAUSED' AND user_id = ?",
				Integer.class, userId("tfuser9"))).isEqualTo(1);
	}

	private ResultActions me(String token, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder)
			throws Exception {
		return mockMvc.perform(builder.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private MvcResult passwordStep(String studentNo) throws Exception {
		return mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", studentNo, "password", PASSWORD)))
				.andExpect(status().isOk()).andReturn();
	}

	private ResultActions secondStep(String challenge, String code) throws Exception {
		return mockMvc.perform(json(post("/api/v1/auth/login/2fa"), Map.of("challenge", challenge, "code", code)));
	}

	/** 앞뒤 한 칸 안에서 맞지 않는 6자리 */
	private static String wrong(String secret, long step) {
		for (int n = 0; ; n++) {
			String candidate = String.format("%06d", n);
			if (Totp.matchingStep(secret, candidate, step) < 0) {
				return candidate;
			}
		}
	}
}
