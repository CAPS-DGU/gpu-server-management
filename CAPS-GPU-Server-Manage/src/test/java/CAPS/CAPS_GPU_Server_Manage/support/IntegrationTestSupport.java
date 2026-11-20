package CAPS.CAPS_GPU_Server_Manage.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.ObjectMapper;

/**
 * 통합 테스트의 공통 준비. 실제 PostgreSQL에서 돌린다.
 * 스키마는 Flyway가 만들고, DB는 Testcontainers가 테스트 동안만 띄운다.
 * .env 파일이나 로컬 DB 없이, Docker만 켜져 있으면 돈다.
 * DB와 애플리케이션은 한 번만 뜨고 모든 테스트 클래스가 함께 쓴다. 그래서 테스트마다 다른 학번으로 계정을 만든다.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTestSupport {

	protected static final String PASSWORD = "start-Pass1234";

	@ServiceConnection
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

	static {
		// 테스트 클래스마다 새로 띄우지 않도록 여기서 한 번만 시작한다. 테스트가 끝나면 Testcontainers가 지운다
		postgres.start();
	}

	/** 서명 키는 저장소에 두지 않는다. 테스트를 돌릴 때마다 새로 만들어 넣는다. */
	@DynamicPropertySource
	static void signingKey(DynamicPropertyRegistry registry) {
		byte[] random = new byte[48];
		new SecureRandom().nextBytes(random);
		String secret = Base64.getEncoder().encodeToString(random);
		registry.add("app.jwt.secret", () -> secret);
	}

	/** 접속 주소는 환경마다 넣는 값이다. 테스트가 PC의 .env에 기대지 않게 여기서 정한다. */
	@DynamicPropertySource
	static void accessHost(DynamicPropertyRegistry registry) {
		registry.add("app.access.host", () -> "gpu.test.example");
	}

	@Autowired
	protected MockMvc mockMvc;

	@Autowired
	protected JdbcTemplate jdbcTemplate;

	@Autowired
	protected PasswordEncoder passwordEncoder;

	@Autowired
	protected ObjectMapper objectMapper;

	/** 가입과 승인을 거치지 않고 계정을 바로 넣는다. 비밀번호는 PASSWORD다. */
	protected void insertUser(String studentNo, String role, String status, boolean mustChangePassword) {
		jdbcTemplate.update(
				"INSERT INTO users (student_no, password_hash, name, role, status, must_change_password) VALUES (?, ?, ?, ?, ?, ?)",
				studentNo, passwordEncoder.encode(PASSWORD), "시험 계정", role, status, mustChangePassword);
	}

	protected int userId(String studentNo) {
		return jdbcTemplate.queryForObject("SELECT id FROM users WHERE student_no = ?", Integer.class, studentNo);
	}

	/** 연구실을 바로 넣고 그 id를 돌려준다. */
	protected int insertLab(String name) {
		return jdbcTemplate.queryForObject("INSERT INTO lab (name) VALUES (?) RETURNING id", Integer.class, name);
	}

	protected MvcResult login(String studentNo, String password) throws Exception {
		return mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", studentNo, "password", password)))
				.andExpect(status().isOk())
				.andReturn();
	}

	protected MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, Map<String, ?> body) {
		return builder.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
	}

	protected static String accessToken(MvcResult result) throws Exception {
		return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
	}

	protected static String bearer(String token) {
		return "Bearer " + token;
	}
}
