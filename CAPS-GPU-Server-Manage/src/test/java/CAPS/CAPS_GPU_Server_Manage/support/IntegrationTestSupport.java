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

	/** Runner 토큰. 저장소에 두지 않고 테스트를 돌릴 때마다 새로 만든다 */
	protected static final String RUNNER_TOKEN = randomSecret();

	/** 서명 키는 저장소에 두지 않는다. 테스트를 돌릴 때마다 새로 만들어 넣는다. */
	@DynamicPropertySource
	static void signingKey(DynamicPropertyRegistry registry) {
		String secret = randomSecret();
		registry.add("app.jwt.secret", () -> secret);
	}

	/** Runner 토큰도 PC의 .env에 기대지 않게 여기서 넣는다. */
	@DynamicPropertySource
	static void runnerToken(DynamicPropertyRegistry registry) {
		registry.add("app.runner.api-token", () -> RUNNER_TOKEN);
	}

	private static String randomSecret() {
		byte[] random = new byte[48];
		new SecureRandom().nextBytes(random);
		return Base64.getEncoder().encodeToString(random);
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

	/** 그래픽카드 모델을 바로 넣고 그 id를 돌려준다. 모델은 측정 보고가 만드는데, 그 API는 Runner 연동 단계에서 생긴다. */
	protected int insertGpuModel(String name, int vramMib, int lossMib, int marginMib) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO gpu_model (name, vram_mib, loss_mib, margin_mib) VALUES (?, ?, ?, ?) RETURNING id",
				Integer.class, name, vramMib, lossMib, marginMib);
	}

	/**
	 * 장비를 바로 넣고 그 id를 돌려준다. 장비는 서버의 연결 보고가 만드는데, 그 API는 Runner 연동 단계에서 생긴다.
	 * 방금 보고가 온 것으로 넣는다. 등록 대기(DISCOVERED)가 아니면 등록과 측정이 끝난 것으로 넣는다.
	 */
	protected int insertNode(String name, String status, Integer labId, Integer maxInstances) {
		boolean registered = !"DISCOVERED".equals(status);
		return jdbcTemplate.queryForObject(
				"INSERT INTO node (name, machine_id, host, lab_id, status, cpu_cores, ram_mib, disk_gb, max_instances, "
						+ "driver_version, reported_gpus, registered_at, calibrated_at, last_heartbeat_at) "
						+ "VALUES (?, ?, '192.168.0.10', ?, ?, 8, 31744, 460, ?, '580.178.04', '시험 카드 × 1', "
						+ "CASE WHEN ? THEN now() END, CASE WHEN ? THEN now() END, now()) RETURNING id",
				Integer.class, name, "test-" + name, labId, status, maxInstances, registered, registered);
	}

	/** 그래픽카드를 바로 넣고 그 id를 돌려준다. 카드는 측정 보고가 만든다. */
	protected int insertGpu(int nodeId, int gpuModelId, int deviceIndex, int poolMib) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO gpu (node_id, gpu_model_id, device_index, pool_mib) VALUES (?, ?, ?, ?) RETURNING id",
				Integer.class, nodeId, gpuModelId, deviceIndex, poolMib);
	}

	/** 장비의 마지막 보고를 그만큼 전으로 돌린다. 0이면 방금 보고가 온 것이다. */
	protected void setHeartbeatSecondsAgo(int nodeId, int seconds) {
		jdbcTemplate.update("UPDATE node SET last_heartbeat_at = now() - make_interval(secs => ?) WHERE id = ?", seconds,
				nodeId);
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
