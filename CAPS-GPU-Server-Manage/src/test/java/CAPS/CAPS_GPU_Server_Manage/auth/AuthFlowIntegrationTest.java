package CAPS.CAPS_GPU_Server_Manage.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.ObjectMapper;

/**
 * 1단계(인증·계정)의 "끝났다는 기준"을 실제 PostgreSQL에서 확인한다.
 * 스키마는 Flyway가 만들고, DB는 Testcontainers가 테스트 동안만 띄운다.
 * .env 파일이나 로컬 DB 없이, Docker만 켜져 있으면 돈다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AuthFlowIntegrationTest {

	private static final String REFRESH_COOKIE = "refresh_token";
	private static final String PASSWORD = "start-Pass1234";

	@Container
	@ServiceConnection
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

	/** 서명 키는 저장소에 두지 않는다. 테스트를 돌릴 때마다 새로 만들어 넣는다. */
	@DynamicPropertySource
	static void signingKey(DynamicPropertyRegistry registry) {
		byte[] random = new byte[48];
		new SecureRandom().nextBytes(random);
		String secret = Base64.getEncoder().encodeToString(random);
		registry.add("app.jwt.secret", () -> secret);
	}

	@Autowired
	MockMvc mockMvc;

	@Autowired
	JdbcTemplate jdbcTemplate;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	ObjectMapper objectMapper;

	@Autowired
	AppProperties appProperties;

	@Test
	@DisplayName("가입 신청 → 승인 전 로그인 거절 → 승인 → 로그인 → 재발급 → 로그아웃")
	void signupApproveLoginRefreshLogout() throws Exception {
		insertUser("flowadmin", "ADMIN", "ACTIVE", false);
		String adminToken = accessToken(login("flowadmin", PASSWORD));

		// 가입 신청: 승인 대기 계정만 생기고 토큰과 쿠키는 없다
		MvcResult signup = mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", "2021113377", "name", "강예린", "password", PASSWORD)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.accessToken").doesNotExist())
				.andReturn();
		assertThat(signup.getResponse().getCookie(REFRESH_COOKIE)).isNull();
		int userId = JsonPath.read(signup.getResponse().getContentAsString(), "$.id");

		// 비밀번호가 맞을 때만 승인 대기를 알려 준다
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

		// 로그인: 액세스 토큰은 본문, 리프레시 토큰은 쿠키
		MvcResult login = login("2021113377", PASSWORD);
		String userToken = accessToken(login);
		Cookie refreshCookie = login.getResponse().getCookie(REFRESH_COOKIE);
		assertThat(refreshCookie).isNotNull();
		assertThat(refreshCookie.isHttpOnly()).isTrue();
		assertThat(refreshCookie.getPath()).isEqualTo("/api/v1/auth");
		assertThat(login.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("SameSite=Strict");

		// 시각은 초 단위의 ISO-8601 UTC로 나간다
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.studentNo").value("2021113377"))
				.andExpect(jsonPath("$.mustChangePassword").value(false))
				.andExpect(jsonPath("$.createdAt", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$")));

		// 일반 사용자는 관리자 API를 부를 수 없다
		mockMvc.perform(post("/api/v1/admin/users/{id}/approve", userId).header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		// 재발급: 리프레시 토큰이 새 값으로 바뀌고, 쓴 토큰은 다시 못 쓴다
		MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andReturn();
		Cookie rotatedCookie = refreshed.getResponse().getCookie(REFRESH_COOKIE);
		assertThat(rotatedCookie.getValue()).isNotEqualTo(refreshCookie.getValue());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

		// 로그아웃 뒤에는 재발급되지 않는다
		mockMvc.perform(post("/api/v1/auth/logout").cookie(rotatedCookie)).andExpect(status().isNoContent());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(rotatedCookie))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
	}

	@Test
	@DisplayName("임시 비밀번호 계정은 비밀번호를 바꾸기 전까지 막히고, 바꾸면 다른 로그인의 리프레시 토큰이 폐기된다")
	void passwordChangeRequired() throws Exception {
		insertUser("tempuser", "STUDENT", "ACTIVE", true);
		MvcResult here = login("tempuser", PASSWORD);
		MvcResult other = login("tempuser", PASSWORD);
		String token = accessToken(here);

		// 내 정보는 볼 수 있지만 다른 API는 막힌다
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

		// 변경 강제가 풀려 이제는 권한 검사까지 간다
		mockMvc.perform(post("/api/v1/admin/users/1/approve").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		// 비밀번호를 바꾼 로그인만 재발급된다
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(other.getResponse().getCookie(REFRESH_COOKIE)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(here.getResponse().getCookie(REFRESH_COOKIE)))
				.andExpect(status().isOk());
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "tempuser", "password", PASSWORD)))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("같은 IP의 가입 신청이 한 시간 한도를 넘으면 429")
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
	@DisplayName("만료된 토큰은 TOKEN_EXPIRED, 토큰이 없으면 TOKEN_INVALID, 없는 경로는 404 오류 응답")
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
		// 형식이 틀린 입력은 어느 필드가 걸렸는지 함께 온다
		mockMvc.perform(json(post("/api/v1/auth/signup"), Map.of("studentNo", "AB", "name", "", "password", "short")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.fieldErrors.length()").value(3));
	}

	private void insertUser(String studentNo, String role, String status, boolean mustChangePassword) {
		jdbcTemplate.update(
				"INSERT INTO users (student_no, password_hash, name, role, status, must_change_password) VALUES (?, ?, ?, ?, ?, ?)",
				studentNo, passwordEncoder.encode(PASSWORD), "시험 계정", role, status, mustChangePassword);
	}

	private MvcResult login(String studentNo, String password) throws Exception {
		return mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", studentNo, "password", password)))
				.andExpect(status().isOk())
				.andReturn();
	}

	private MockHttpServletRequestBuilder signupFrom(String remoteAddr, String studentNo) {
		return json(post("/api/v1/auth/signup"), Map.of("studentNo", studentNo, "name", "제한 확인", "password", PASSWORD))
				.with(request -> {
					request.setRemoteAddr(remoteAddr);
					return request;
				});
	}

	private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, Map<String, ?> body) {
		return builder.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
	}

	private static String accessToken(MvcResult result) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
	}

	private static String bearer(String token) {
		return "Bearer " + token;
	}
}
