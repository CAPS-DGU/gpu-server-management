package CAPS.CAPS_GPU_Server_Manage.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;

/** 가입 신청, 로그인, 재발급, 로그아웃, 비밀번호 변경과 시도 제한을 실제 PostgreSQL과 Redis에서 확인한다. */
class AuthFlowIntegrationTest extends IntegrationTestSupport {

	private static final String REFRESH_COOKIE = "refresh_token";

	@Autowired
	AppProperties appProperties;

	@Autowired
	UserService userService;

	@Test
	@DisplayName("가입 신청 → 승인 전 로그인 거절 → 승인 → 로그인 → 재발급 → 로그아웃")
	void signupApproveLoginRefreshLogout() throws Exception {
		insertUser("flowadmin", "ADMIN", "ACTIVE", false);
		String adminToken = accessToken(login("flowadmin", PASSWORD));

		// 가입 신청: 승인 대기 계정만 생기고 토큰과 쿠키는 없다
		MvcResult signup = mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", "2021113377", "name", "강예린", "password", PASSWORD, "consent", true)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.accessToken").doesNotExist())
				.andReturn();
		assertThat(signup.getResponse().getCookie(REFRESH_COOKIE)).isNull();
		int userId = JsonPath.read(signup.getResponse().getContentAsString(), "$.id");

		// 비밀번호가 맞을 때만 승인 대기 상태를 알려 준다
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "2021113377", "password", PASSWORD)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCOUNT_PENDING"));
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "2021113377", "password", "wrong-Pass1")))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

		// 승인
		mockMvc.perform(post("/api/v1/admin/users/{id}/approve", userId).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.role").value("STUDENT"));
		mockMvc.perform(post("/api/v1/admin/users/{id}/approve", userId).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("USER_NOT_PENDING"));

		// 로그인: 액세스 토큰은 응답 본문으로, 리프레시 토큰은 쿠키로 전달된다
		MvcResult login = login("2021113377", PASSWORD);
		String userToken = accessToken(login);
		Cookie refreshCookie = login.getResponse().getCookie(REFRESH_COOKIE);
		assertThat(refreshCookie).isNotNull();
		assertThat(refreshCookie.isHttpOnly()).isTrue();
		assertThat(refreshCookie.getPath()).isEqualTo("/api/v1/auth");
		assertThat(login.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("SameSite=Strict");

		// 시각은 초 단위의 ISO-8601 UTC 형식으로 반환된다
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.studentNo").value("2021113377"))
				.andExpect(jsonPath("$.mustChangePassword").value(false))
				.andExpect(jsonPath("$.createdAt", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$")));

		// 일반 사용자는 관리자 API를 호출할 수 없다
		mockMvc.perform(post("/api/v1/admin/users/{id}/approve", userId).header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		// 재발급: 리프레시 토큰이 새 값으로 바뀌고, 사용한 토큰은 다시 사용할 수 없다
		MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andReturn();
		Cookie rotatedCookie = refreshed.getResponse().getCookie(REFRESH_COOKIE);
		assertThat(rotatedCookie.getValue()).isNotEqualTo(refreshCookie.getValue());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

		// 재발급해도 로그인 세션은 그대로라, 먼저 받은 액세스 토큰도 만료 전까지 사용할 수 있다
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
				.andExpect(status().isOk());

		// 로그아웃 뒤에는 재발급되지 않고, 이미 발급된 액세스 토큰도 바로 사용할 수 없다
		mockMvc.perform(post("/api/v1/auth/logout").cookie(rotatedCookie)).andExpect(status().isNoContent());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(rotatedCookie))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(accessToken(refreshed))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
	}

	@Test
	@DisplayName("임시 비밀번호 계정은 비밀번호를 바꾸기 전까지 다른 API를 사용할 수 없고, 바꾸면 다른 로그인은 바로 끊긴다")
	void passwordChangeRequired() throws Exception {
		insertUser("tempuser", "STUDENT", "ACTIVE", true);
		MvcResult here = login("tempuser", PASSWORD);
		MvcResult other = login("tempuser", PASSWORD);
		String token = accessToken(here);

		// 내 정보는 조회할 수 있지만 다른 API는 거절된다
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.mustChangePassword").value(true));
		mockMvc.perform(post("/api/v1/admin/users/1/approve").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

		mockMvc.perform(json(patch("/api/v1/users/me/password"),
				Map.of("currentPassword", "wrong-Pass1", "newPassword", "next-Pass5678"))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));
		mockMvc.perform(json(patch("/api/v1/users/me/password"),
				Map.of("currentPassword", PASSWORD, "newPassword", "next-Pass5678"))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isNoContent());

		// 변경 강제가 해제되어 이제는 권한 검사에서 거절된다
		mockMvc.perform(post("/api/v1/admin/users/1/approve").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		// 비밀번호를 바꾼 로그인만 남는다. 다른 로그인은 액세스 토큰도 바로 사용할 수 없고 재발급도 되지 않는다
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(accessToken(other))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(other.getResponse().getCookie(REFRESH_COOKIE)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(here.getResponse().getCookie(REFRESH_COOKIE)))
				.andExpect(status().isOk());
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "tempuser", "password", PASSWORD)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("같은 IP의 가입 신청이 한 시간 한도를 넘으면 429를 반환한다")
	void signupRateLimit() throws Exception {
		int limit = appProperties.signup().maxPerIpPerHour();
		for (int i = 0; i < limit; i++) {
			mockMvc.perform(signupFrom("203.0.113.7", "rate%04d".formatted(i))).andExpect(status().isCreated());
		}
		mockMvc.perform(signupFrom("203.0.113.7", "rate9999"))
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
		// 다른 주소는 영향을 받지 않는다
		mockMvc.perform(signupFrom("203.0.113.8", "rate9998")).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("만료된 토큰에는 TOKEN_EXPIRED, 토큰이 없으면 TOKEN_INVALID, 없는 경로에는 404를 반환하고, 형식이 잘못된 입력과 1MB를 넘는 본문은 400으로 거절한다")
	void tokenErrorsAndUnknownPath() throws Exception {
		Instant now = Instant.now();
		String expired = Jwts.builder()
				.subject("1")
				.issuedAt(Date.from(now.minus(2, ChronoUnit.HOURS)))
				.expiration(Date.from(now.minus(1, ChronoUnit.HOURS)))
				.signWith(Keys.hmacShaKeyFor(appProperties.jwt().secret().getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
				.compact();

		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(expired)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));
		mockMvc.perform(get("/api/v1/users/me"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		mockMvc.perform(get("/no-such-path"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.message").isNotEmpty());
		// 형식이 잘못된 입력이면 검증에 실패한 필드도 함께 반환된다
		mockMvc.perform(json(post("/api/v1/auth/signup"), Map.of("studentNo", "AB", "name", "", "password", "short", "consent", true)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.fieldErrors.length()").value(3));
		// 이름은 관리자 화면에 그대로 표시되는 값이다. 태그로 해석될 수 있는 기호는 허용하지 않는다
		mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", "tagname01", "name", "<img src=x onerror=alert(1)>", "password", PASSWORD, "consent", true)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
		// 줄바꿈 없는 공백(U+00A0)만 있는 이름은 빈 이름과 같다. 앞뒤 공백을 제거해도 남으므로 형식 검사에서 거절한다
		mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", "nbspname01", "name", "\u00A0\u00A0", "password", PASSWORD, "consent", true)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
		// JSON이 아닌 본문에는 415와 그에 맞는 오류 코드를 반환한다
		mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("studentNo=nosuch0000"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
		// 본문이 1MB를 넘으면 끝까지 읽지 않고 거절한다. 알 수 없는 필드에 담아 보내도 마찬가지다
		mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"studentNo\": \"nosuch0000\", \"password\": \"wrong-Pass9999\", \"filler\": \""
						+ "a".repeat(1_100_000) + "\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	@DisplayName("비밀번호를 한도만큼 틀린 계정은 로그인과 비밀번호 변경이 한동안 거절되고, 그동안에는 맞는 비밀번호도 거절된다")
	void repeatedWrongPasswordsAreLimited() throws Exception {
		insertUser("lockme01", "STUDENT", "ACTIVE", false);
		insertUser("lockme02", "STUDENT", "ACTIVE", false);
		int limit = appProperties.auth().passwordAttempts().maxFailuresPerAccount();

		for (int i = 0; i < limit; i++) {
			mockMvc.perform(loginFrom("203.0.113.40", "lockme01", "wrong-Pass9999"))
					.andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		}
		// 한도를 채우면 맞는 비밀번호도 거절한다. 다른 IP에서 요청해도 마찬가지다
		mockMvc.perform(loginFrom("203.0.113.40", "lockme01", PASSWORD))
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
		mockMvc.perform(loginFrom("203.0.113.41", "lockme01", PASSWORD)).andExpect(status().isTooManyRequests());

		// 없는 학번도 같은 횟수에서 차단된다. 차단 여부로는 학번이 존재하는지 알 수 없다
		for (int i = 0; i < limit; i++) {
			mockMvc.perform(loginFrom("203.0.113.42", "nosuch0001", "wrong-Pass9999"))
					.andExpect(status().isUnauthorized())
					.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		}
		mockMvc.perform(loginFrom("203.0.113.42", "nosuch0001", "wrong-Pass9999"))
				.andExpect(status().isTooManyRequests());

		// 다른 계정은 같은 IP에서도 그대로 로그인된다. 비밀번호 변경에서 현재 비밀번호를 틀린 것도 같은 횟수로 센다
		String token = accessToken(mockMvc.perform(loginFrom("203.0.113.40", "lockme02", PASSWORD))
				.andExpect(status().isOk())
				.andReturn());
		for (int i = 0; i < limit; i++) {
			changePassword(token, "wrong-Pass9999")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("PASSWORD_MISMATCH"));
		}
		changePassword(token, PASSWORD)
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
		mockMvc.perform(loginFrom("203.0.113.43", "lockme02", PASSWORD)).andExpect(status().isTooManyRequests());
	}

	@Test
	@DisplayName("같은 학번의 가입 신청이 동시에 들어오면 하나만 통과하고, 저장 중에 발생한 다른 DB 오류는 학번 중복으로 응답하지 않는다")
	void signupConflictOnlyForDuplicateStudentNo() throws Exception {
		int requests = 5;
		ExecutorService pool = Executors.newFixedThreadPool(requests);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> responses = new ArrayList<>();
			for (int i = 0; i < requests; i++) {
				responses.add(pool.submit(() -> {
					start.await();
					return mockMvc.perform(signupFrom("203.0.113.21", "race0001")).andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> response : responses) {
				statuses.add(response.get());
			}
			// 중복 확인을 통과한 뒤 저장할 때 유니크 제약을 위반한 요청에도 409를 반환한다
			assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409, 409);
		} finally {
			pool.shutdownNow();
		}

		// 유니크 제약 위반이 아닌 오류(이름이 컬럼 길이를 초과함)는 중복으로 바꾸지 않고 그대로 던진다
		assertThatThrownBy(() -> userService.registerPending("toolong01", "가".repeat(51), PASSWORD))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	@DisplayName("널 문자가 포함된 입력은 DB까지 가지 않고 400으로 거절된다")
	void rejectsNulCharacter() throws Exception {
		assertAll(
				// 로그인 학번은 조회 조건으로 사용된다
				() -> mockMvc.perform(json(post("/api/v1/auth/login"),
						Map.of("studentNo", "2021\u00003377", "password", PASSWORD)))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.code").value("VALIDATION_FAILED")),
				// 가입 이름은 그대로 저장된다
				() -> mockMvc.perform(json(post("/api/v1/auth/signup"),
						Map.of("studentNo", "nulname01", "name", "강\u0000예린", "password", PASSWORD, "consent", true)))
						.andExpect(status().isBadRequest())
						.andExpect(jsonPath("$.code").value("VALIDATION_FAILED")));
	}

	private MockHttpServletRequestBuilder loginFrom(String remoteAddr, String studentNo, String password) {
		return json(post("/api/v1/auth/login"), Map.of("studentNo", studentNo, "password", password))
				.with(request -> {
					request.setRemoteAddr(remoteAddr);
					return request;
				});
	}

	private ResultActions changePassword(String token, String currentPassword) throws Exception {
		return mockMvc.perform(json(patch("/api/v1/users/me/password"),
				Map.of("currentPassword", currentPassword, "newPassword", "next-Pass5678"))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private MockHttpServletRequestBuilder signupFrom(String remoteAddr, String studentNo) {
		return json(post("/api/v1/auth/signup"), Map.of("studentNo", studentNo, "name", "제한 확인", "password", PASSWORD, "consent", true))
				.with(request -> {
					request.setRemoteAddr(remoteAddr);
					return request;
				});
	}
}
