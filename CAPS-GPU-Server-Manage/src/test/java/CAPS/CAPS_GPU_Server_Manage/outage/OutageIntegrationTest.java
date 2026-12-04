package CAPS.CAPS_GPU_Server_Manage.outage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.event.service.NodeMonitorJob;
import CAPS.CAPS_GPU_Server_Manage.global.security.NodeTokens;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 보고 끊김: 감시가 끊김을 열고 하트비트가 닫으며 원인을 정한다. 끊긴 동안은 과금하지 않고, 오래 끊긴 인스턴스는 연락 끊김으로 보이며
 * 사용자의 동시 인스턴스 수에 세지 않는다. 관리자는 끊김 기록을 보고 확인 표시를 한다.
 */
class OutageIntegrationTest extends IntegrationTestSupport {

	private static final String HEARTBEAT = "/internal/runner/heartbeat";
	private static final Instant RUNNER_STARTED = Instant.parse("2026-11-20T01:00:00Z");
	private static final Instant BOOTED = Instant.parse("2026-10-15T03:00:00Z");

	@Autowired
	private NodeMonitorJob nodeMonitorJob;

	@Autowired
	private CreditService creditService;

	@Autowired
	private InstanceRepository instanceRepository;

	@Autowired
	private jakarta.persistence.EntityManager entityManager;

	@Test
	@DisplayName("감시가 끊김을 열고, runner와 부팅 시각이 그대로인 하트비트가 연결 끊김으로 닫는다. 끊길 때의 인스턴스를 남긴다")
	void networkOutage() throws Exception {
		Stage stage = stage("out-net");
		heartbeat(stage, RUNNER_STARTED, BOOTED).andExpect(status().isNoContent());
		int instanceId = running(stage, "outnet1", 60);
		setHeartbeatSecondsAgo(stage.nodeId(), 600);

		nodeMonitorJob.run();
		Map<String, Object> open = outage(stage.nodeId());
		assertThat(open.get("ended_at")).isNull();
		assertThat(jdbcTemplate.queryForList("SELECT instance_id FROM node_outage_instance WHERE outage_id = ?",
				Long.class, open.get("id"))).containsExactly((long) instanceId);

		heartbeat(stage, RUNNER_STARTED, BOOTED).andExpect(status().isNoContent());
		assertThat(outage(stage.nodeId())).containsEntry("cause", "NETWORK");
	}

	@Test
	@DisplayName("감시가 알아채기 전에 다시 온 하트비트도 끊김을 남기고, 부팅 시각이 바뀌었으면 서버 재시작, runner만 바뀌었으면 runner 재시작이다")
	void causesFromHeartbeat() throws Exception {
		Stage reboot = stage("out-reboot");
		heartbeat(reboot, RUNNER_STARTED, BOOTED);
		setHeartbeatSecondsAgo(reboot.nodeId(), 120);
		heartbeat(reboot, Instant.now(), Instant.now().minusSeconds(90)).andExpect(status().isNoContent());
		assertThat(outage(reboot.nodeId())).containsEntry("cause", "REBOOT");

		Stage restart = stage("out-runner");
		heartbeat(restart, RUNNER_STARTED, BOOTED);
		setHeartbeatSecondsAgo(restart.nodeId(), 45);
		heartbeat(restart, Instant.now(), BOOTED).andExpect(status().isNoContent());
		assertThat(outage(restart.nodeId())).containsEntry("cause", "RUNNER_RESTART");

		// 자동 업데이트 중에 재부팅한 장비의 끊김은 원인이 자동 업데이트다
		Stage update = stage("out-update");
		heartbeat(update, RUNNER_STARTED, BOOTED);
		jdbcTemplate.update("UPDATE node SET update_state = 'UPDATING', update_started_at = now() WHERE id = ?", update.nodeId());
		setHeartbeatSecondsAgo(update.nodeId(), 120);
		heartbeat(update, Instant.now(), Instant.now().minusSeconds(90)).andExpect(status().isNoContent());
		assertThat(outage(update.nodeId())).containsEntry("cause", "UPDATE");

		// 끊김 기준(30초)보다 짧은 간격은 남기지 않는다
		Stage brief = stage("out-brief");
		heartbeat(brief, RUNNER_STARTED, BOOTED);
		setHeartbeatSecondsAgo(brief.nodeId(), 10);
		heartbeat(brief, RUNNER_STARTED, BOOTED);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM node_outage WHERE node_id = ?", Integer.class,
				brief.nodeId())).isZero();
	}

	@Test
	@org.springframework.transaction.annotation.Transactional
	@DisplayName("끊긴 시간은 과금하지 않는다: 3시간 실행 중 1시간 끊겼으면 2시간분을 정산하고 과금하지 않은 시간을 남긴다")
	void outageIsNotCharged() {
		Stage stage = stage("out-bill");
		int instanceId = running(stage, "outbill", 180);
		Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		jdbcTemplate.update("INSERT INTO node_outage (node_id, started_at, detected_at, ended_at, cause) VALUES (?, ?, ?, ?, 'NETWORK')",
				stage.nodeId(), java.sql.Timestamp.from(now.minusSeconds(7200)), java.sql.Timestamp.from(now.minusSeconds(7170)),
				java.sql.Timestamp.from(now.minusSeconds(3600)));
		// 백엔드 재시작은 서버를 쓸 수 있었으므로 과금한다
		jdbcTemplate.update("INSERT INTO node_outage (node_id, started_at, detected_at, ended_at, cause) VALUES (?, ?, ?, ?, 'BACKEND_RESTART')",
				stage.nodeId(), java.sql.Timestamp.from(now.minusSeconds(1800)), java.sql.Timestamp.from(now.minusSeconds(1790)),
				java.sql.Timestamp.from(now.minusSeconds(1700)));
		jdbcTemplate.update("UPDATE instance SET started_at = ?, ended_at = ?, status = 'STOPPED' WHERE id = ?",
				java.sql.Timestamp.from(now.minusSeconds(10800)), java.sql.Timestamp.from(now), instanceId);
		Instance instance = instanceRepository.findById((long) instanceId).orElseThrow();
		BigDecimal before = balance(stage.studentNo());
		creditService.settle(instance);
		// 요율 4 × 2시간 = 8
		assertThat(before.subtract(balance(stage.studentNo()))).isEqualByComparingTo("8.00");
		assertThat(instance.getUnbilledSeconds()).isEqualTo(3600);
	}

	@Test
	@DisplayName("10분 넘게 보고가 끊긴 서버의 인스턴스는 연락 끊김으로 보이고, 끊긴 동안 추정 사용분이 늘지 않는다")
	void lostInstance() throws Exception {
		Stage stage = stage("out-lost");
		int instanceId = running(stage, "outlost", 60);
		String token = accessToken(login(stage.studentNo(), PASSWORD));
		setHeartbeatSecondsAgo(stage.nodeId(), 900);
		nodeMonitorJob.run();

		mockMvc.perform(get("/api/v1/instances/{id}", instanceId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.serverResponding").value(false))
				.andExpect(jsonPath("$.lost").value(true))
				.andExpect(jsonPath("$.unbilledSeconds").value(org.hamcrest.Matchers.greaterThanOrEqualTo(899)));
		assertThat(instanceRepository.countActiveByUserId((long) userId(stage.studentNo()),
				Instant.now().minusSeconds(600))).isZero();
	}

	@Test
	@DisplayName("관리자는 끊김 기록과 끊길 때의 인스턴스를 보고, 확인 표시를 하면 끝난 끊김은 개요 목록에서 내려간다")
	void adminSeesAndAcknowledges() throws Exception {
		Stage stage = stage("out-admin");
		heartbeat(stage, RUNNER_STARTED, BOOTED);
		running(stage, "outadm", 30);
		setHeartbeatSecondsAgo(stage.nodeId(), 300);
		nodeMonitorJob.run();
		heartbeat(stage, RUNNER_STARTED, BOOTED);
		long outageId = ((Number) outage(stage.nodeId()).get("id")).longValue();

		insertUser("outsupervisor", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("outsupervisor", PASSWORD));
		String path = "$[?(@.id == 'server-%d')]".formatted(outageId);
		mockMvc.perform(get("/api/v1/admin/incidents").param("attention", "true").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath(path + ".cause").value(org.hamcrest.Matchers.contains("NETWORK")))
				.andExpect(jsonPath(path + ".node.name").value(org.hamcrest.Matchers.contains("out-admin")))
				.andExpect(jsonPath(path + ".instances[0].user.studentNo").value(org.hamcrest.Matchers.contains(stage.studentNo())))
				.andExpect(jsonPath(path + ".instances[0].survived").value(org.hamcrest.Matchers.contains(true)))
				.andExpect(jsonPath(path + ".chargingPaused").value(org.hamcrest.Matchers.contains(true)));

		mockMvc.perform(post("/api/v1/admin/incidents/server-{id}/acknowledge", outageId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/v1/admin/incidents").param("attention", "true").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath(path).isEmpty());
		// 학생은 볼 수 없다
		mockMvc.perform(get("/api/v1/admin/incidents").header(HttpHeaders.AUTHORIZATION,
				bearer(accessToken(login(stage.studentNo(), PASSWORD))))).andExpect(status().isForbidden());
	}

	// ── 준비 ──

	private record Stage(int nodeId, String token, int tierId, int imageId, int gpuId, String studentNo) {
	}

	/** 장비(토큰 포함), 카드, 티어, 이미지, 그 장비를 쓰는 사용자 */
	private Stage stage(String name) {
		int nodeId = insertNode(name, "ACTIVE", null, 8);
		String token = "tfxn_" + name + "_" + Long.toHexString(System.nanoTime());
		jdbcTemplate.update("UPDATE node SET token_hash = ? WHERE id = ?", NodeTokens.hash(token), nodeId);
		int modelId = insertGpuModel("시험 카드 " + name, 12288, 200, 64);
		int gpuId = insertGpu(nodeId, modelId, 0, 12000);
		int tierId = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour) "
				+ "VALUES (?, 4096, 20, 4) RETURNING id", Integer.class, "o." + name);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES (?, 'RUNTIME', "
				+ "'registry.test.example/out:1') RETURNING id", Integer.class, "끊김 시험 " + name);
		String studentNo = name.replace("-", "");
		insertUser(studentNo, "RESEARCHER", "ACTIVE", false);
		jdbcTemplate.update("UPDATE users SET credit_balance = 100 WHERE student_no = ?", studentNo);
		return new Stage(nodeId, token, tierId, imageId, gpuId, studentNo);
	}

	/** minutesAgo분 전부터 실행 중인 인스턴스 */
	private int running(Stage stage, String name, int minutesAgo) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
						+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) "
						+ "VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', 4096, 4300, 4, 20, 'registry.test.example/out:1', "
						+ "now() - make_interval(mins => ?)) RETURNING id",
				Integer.class, userId(stage.studentNo()), stage.tierId(), stage.imageId(), stage.gpuId(), name,
				stage.studentNo() + "-" + name, minutesAgo);
	}

	private ResultActions heartbeat(Stage stage, Instant runnerStartedAt, Instant bootedAt) throws Exception {
		String body = "{\"sentAt\": \"%s\", \"nodes\": [{\"nodeId\": %d, \"reachable\": true, \"runnerStartedAt\": \"%s\", \"bootedAt\": \"%s\"}]}"
				.formatted(Instant.now(), stage.nodeId(), runnerStartedAt, bootedAt);
		return mockMvc.perform(post(HEARTBEAT).header(HttpHeaders.AUTHORIZATION, bearer(stage.token()))
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private Map<String, Object> outage(int nodeId) {
		return jdbcTemplate.queryForMap("SELECT * FROM node_outage WHERE node_id = ? ORDER BY id DESC LIMIT 1", nodeId);
	}

	private BigDecimal balance(String studentNo) {
		entityManager.flush();
		return jdbcTemplate.queryForObject("SELECT credit_balance FROM users WHERE student_no = ?", BigDecimal.class, studentNo);
	}
}
