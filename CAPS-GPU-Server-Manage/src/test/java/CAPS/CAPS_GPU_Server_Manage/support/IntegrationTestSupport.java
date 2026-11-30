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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.ObjectMapper;

/**
 * 통합 테스트의 공통 설정. 실제 PostgreSQL과 Redis에서 실행한다.
 * 스키마는 Flyway가 만들고, DB와 Redis는 테스트가 실행되는 동안에만 Testcontainers가 실행한다.
 * .env 파일이나 로컬 DB는 필요 없고, Docker만 실행 중이면 된다.
 * DB, Redis, 애플리케이션은 한 번만 시작하고 모든 테스트 클래스가 함께 사용한다. 그래서 테스트마다 다른 학번으로 계정을 만든다.
 */
// 사람 확인은 CaptchaIntegrationTest에서만 켠다(다른 테스트는 가입과 로그인 실패를 그대로 시험한다). 하위 클래스의 @TestPropertySource가 이 값을 덮는다
@TestPropertySource(properties = { "app.captcha.signup=false", "app.captcha.failures-before-login=1000",
		"app.captcha.failures-before-login-per-ip=1000",
		// 서비스 상태를 담아 두지 않는다(시험은 공지와 장비를 바꾸고 바로 읽는다)
		"app.status.cache-seconds=0",
		// 리프레시 토큰 재사용 허용 시간은 RefreshReuseWindowIntegrationTest에서만 켠다(다른 테스트는 재사용 즉시 차단을 시험한다)
		"app.auth.refresh-reuse-window=0s",
		// 시험은 장비의 보고 시각을 직접 바꾸고 바로 감시를 돌린다
		"app.node.startup-grace=0s" })
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTestSupport {

	protected static final String PASSWORD = "start-Pass1234";

	@ServiceConnection
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

	/** 로그인 세션을 저장하는 Redis */
	static final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

	static {
		// 테스트 클래스마다 새로 실행하지 않도록 여기서 한 번만 시작한다. 테스트가 끝나면 Testcontainers가 삭제한다
		postgres.start();
		redis.start();
	}

	@DynamicPropertySource
	static void redisConnection(DynamicPropertyRegistry registry) {
		registry.add("spring.data.redis.host", redis::getHost);
		registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
	}

	/** Runner 토큰. 저장소에 두지 않고 테스트를 실행할 때마다 새로 만든다 */
	protected static final String RUNNER_TOKEN = randomSecret();

	/** 서명 키는 저장소에 두지 않는다. 테스트를 실행할 때마다 새로 만들어 설정한다. */
	@DynamicPropertySource
	static void signingKey(DynamicPropertyRegistry registry) {
		String secret = randomSecret();
		registry.add("app.jwt.secret", () -> secret);
	}

	/** Runner 토큰도 PC의 .env에 의존하지 않도록 여기서 설정한다. */
	@DynamicPropertySource
	static void runnerToken(DynamicPropertyRegistry registry) {
		registry.add("app.runner.api-token", () -> RUNNER_TOKEN);
	}

	/** SSH 게이트웨이 토큰. Runner 토큰처럼 실행할 때마다 새로 만든다 */
	protected static final String GATEWAY_TOKEN = randomSecret();

	/** 게이트웨이가 인스턴스에 접속할 때 쓰는 공개 키(시험용 값) */
	protected static final String GATEWAY_PUBLIC_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIGatewayTestKeyOnly gateway@test";

	@DynamicPropertySource
	static void gateway(DynamicPropertyRegistry registry) {
		registry.add("app.gateway.api-token", () -> GATEWAY_TOKEN);
		registry.add("app.access.gateway-public-key", () -> GATEWAY_PUBLIC_KEY);
	}

	private static String randomSecret() {
		byte[] random = new byte[48];
		new SecureRandom().nextBytes(random);
		return Base64.getEncoder().encodeToString(random);
	}

	/** 접속 주소는 환경마다 설정하는 값이다. 테스트가 PC의 .env에 의존하지 않도록 여기서 지정한다. */
	@DynamicPropertySource
	static void accessHost(DynamicPropertyRegistry registry) {
		registry.add("app.access.host", () -> "gpu.test.example");
		registry.add("app.notebook.host", () -> NOTEBOOK_HOST);
	}

	/** 노트북 프록시의 호스트. 설정되어 있으므로 노트북을 켠 인스턴스는 배치될 때 노트북 터널 포트를 받는다 */
	protected static final String NOTEBOOK_HOST = "nb.test.example";

	@Autowired
	protected MockMvc mockMvc;

	@Autowired
	protected JdbcTemplate jdbcTemplate;

	@Autowired
	protected PasswordEncoder passwordEncoder;

	@Autowired
	protected ObjectMapper objectMapper;

	/** 가입과 승인을 거치지 않고 계정을 직접 넣는다. 비밀번호는 PASSWORD다. 가입한 계정처럼 개인정보 동의 기록이 있다. */
	protected void insertUser(String studentNo, String role, String status, boolean mustChangePassword) {
		jdbcTemplate.update(
				"INSERT INTO users (student_no, password_hash, name, role, status, must_change_password, consent_version, consent_at) "
						+ "VALUES (?, ?, ?, ?, ?, ?, '2026-11-29', now())",
				studentNo, passwordEncoder.encode(PASSWORD), "시험 계정", role, status, mustChangePassword);
	}

	protected int userId(String studentNo) {
		return jdbcTemplate.queryForObject("SELECT id FROM users WHERE student_no = ?", Integer.class, studentNo);
	}

	/** 연구실을 직접 넣고 id를 반환한다. */
	protected int insertLab(String name) {
		return jdbcTemplate.queryForObject("INSERT INTO lab (name) VALUES (?) RETURNING id", Integer.class, name);
	}

	/** 그래픽카드 모델을 직접 넣고 id를 반환한다. 모델은 측정 보고가 만드는데, 측정 보고 처리는 아직 구현하지 않았다. */
	protected int insertGpuModel(String name, int vramMib, int lossMib, int marginMib) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO gpu_model (name, vram_mib, loss_mib, margin_mib) VALUES (?, ?, ?, ?) RETURNING id",
				Integer.class, name, vramMib, lossMib, marginMib);
	}

	/**
	 * 장비를 직접 넣고 id를 반환한다. 장비는 서버의 연결 보고가 만드는데, 연결 보고 처리는 아직 구현하지 않았다.
	 * 방금 보고한 상태로 넣는다. 등록 대기(DISCOVERED)가 아니면 등록과 측정이 끝난 상태로 넣는다.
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

	/** 그래픽카드를 직접 넣고 id를 반환한다. 카드는 측정 보고가 만든다. */
	protected int insertGpu(int nodeId, int gpuModelId, int deviceIndex, int poolMib) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO gpu (node_id, gpu_model_id, device_index, pool_mib) VALUES (?, ?, ?, ?) RETURNING id",
				Integer.class, nodeId, gpuModelId, deviceIndex, poolMib);
	}

	/** 시험용 인스턴스 티어를 직접 넣고 id를 반환한다. gpuIds의 카드 모델을 그 티어에 넣는다(관리자가 직접 정한 것으로) */
	protected int insertTestTier(String name, int... gpuIds) {
		int gradeId = jdbcTemplate.queryForObject("INSERT INTO gpu_grade (name, rank, credit_per_gib_hour, model_rules) "
				+ "VALUES (?, 50, 0, '') RETURNING id", Integer.class, name);
		for (int gpuId : gpuIds) {
			jdbcTemplate.update("UPDATE gpu_model SET grade_id = ?, grade_manual = TRUE "
					+ "WHERE id = (SELECT gpu_model_id FROM gpu WHERE id = ?)", gradeId, gpuId);
		}
		return gradeId;
	}

	/**
	 * 티어에 나눠 쓰는 VRAM 선택지를 직접 넣고 id를 반환한다.
	 * API로 만들면 선택지의 이름과 요율이 티어에서 정해져(이름 "티어 VRAM", 요율 = 티어 요율 × GiB) 시험의 값을 맞추기 어렵다.
	 */
	protected int insertTestOption(int gradeId, String name, int usableMib, String creditPerHour, boolean practice) {
		return jdbcTemplate.queryForObject("INSERT INTO tier (name, color, usable_mib, compute_mode, disk_quota_gb, "
				+ "credit_per_hour, practice, enabled, grade_id, kind, card_count, vram_gib) "
				+ "VALUES (?, 'GRAY', ?, 'UNLIMITED', 100, ?::numeric, ?, TRUE, ?, 'SLICE', 1, ?) RETURNING id", Integer.class,
				name, usableMib, creditPerHour, practice, gradeId, Math.max(1, (usableMib + 1023) / 1024));
	}

	/** 선택지 하나뿐인 시험용 티어를 만들고 gpuIds의 카드 모델을 그 티어에 넣는다. 선택지 id를 반환한다 */
	protected int insertTestOption(String name, int usableMib, String creditPerHour, int... gpuIds) {
		return insertTestOption(insertTestTier("T " + name, gpuIds), name, usableMib, creditPerHour, false);
	}

	/** 장비의 마지막 보고 시각을 seconds초 전으로 바꾼다. 0이면 방금 보고한 것이 된다. */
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
