package CAPS.CAPS_GPU_Server_Manage.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 장비마다 도는 Runner가 백엔드의 Runner 연동 API로 장비를 붙이고 인스턴스를 실행하고 종료하는 흐름을 API만으로 확인한다.
 * 연결 → 등록 → 측정 → 운영 시작 → 생성 → 선점 → 실행 → 종료 순서이고, 다른 장비의 Runner가 끼어드는 경우를 함께 본다.
 * 숫자는 RTX 3060 12GB의 예(풀 11,891, 손실 192, 초과분 40 → 여유분 96)를 따른다.
 */
class RunnerFlowIntegrationTest extends IntegrationTestSupport {

	private static final String CONNECT = "/internal/runner/nodes/connect";
	private static final String HEARTBEAT = "/internal/runner/heartbeat";
	private static final String SYNC = "/internal/runner/sync";
	private static final String NODES = "/api/v1/admin/nodes";
	private static final String ADMIN_TIERS = "/api/v1/admin/tiers";
	private static final String INSTANCES = "/api/v1/instances";
	private static final String UPDATE = "/internal/runner/nodes/{nodeId}/update";
	private static final String IMAGE = "registry.test.example/work@sha256:" + "a".repeat(64);

	@Test
	@DisplayName("연결부터 종료까지: 연결 보고가 장비별 토큰을 한 번 발급하고, 측정과 운영 시작 뒤 Runner가 선점한 인스턴스를 실행하고 종료한다")
	void connectCalibratePlaceRunStop() throws Exception {
		insertUser("flowadmin1", "ADMIN", "ACTIVE", false);
		insertUser("flowuser1", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("flowadmin1", PASSWORD));
		String user = accessToken(login("flowuser1", PASSWORD));

		// 연결: 처음에는 등록 대기 장비가 생기고 장비별 토큰을 받는다. 같은 서버가 다시 연결하면 같은 장비이고 토큰은 다시 주지 않는다
		String connected = connect("flow-machine-1", "flow-gpu1")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DISCOVERED"))
				.andExpect(jsonPath("$.nodeToken", startsWith("tfxn_")))
				.andReturn().getResponse().getContentAsString();
		int nodeId = JsonPath.read(connected, "$.nodeId");
		String token = JsonPath.read(connected, "$.nodeToken");
		connect("flow-machine-1", "flow-gpu1")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.nodeId").value(nodeId))
				.andExpect(jsonPath("$.nodeToken").doesNotExist());

		// 등록 → 측정 중. Runner는 동기화로 자기 장비가 측정 중인 것을 보고 측정 결과를 보낸다
		call(admin, post(NODES + "/{id}/register", nodeId), "{\"name\": \"flow-gpu1\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PENDING"));
		runner(token, get(SYNC))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.nodes", hasSize(1)))
				.andExpect(jsonPath("$.nodes[0].nodeId").value(nodeId))
				.andExpect(jsonPath("$.nodes[0].status").value("PENDING"))
				.andExpect(jsonPath("$.instances", hasSize(0)));
		runner(token, post("/internal/runner/nodes/{id}/calibration", nodeId), calibration("GPU-flow-1-0"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("READY"));

		// 카드가 생겼다. 여유분은 Runner와 같은 식으로 구한다: max(64, 32단위로 올린 (40 + 32)) = 96
		String nodes = call(admin, get(NODES)).andReturn().getResponse().getContentAsString();
		List<Integer> gpuIds = JsonPath.read(nodes, "$[?(@.id == %d)].gpus[0].id".formatted(nodeId));
		int gpuId = gpuIds.get(0);
		List<Integer> margins = JsonPath.read(nodes, "$[?(@.id == %d)].gpus[0].marginMib".formatted(nodeId));
		assertThat(margins).containsExactly(96);
		List<Integer> maxInstances = JsonPath.read(nodes, "$[?(@.id == %d)].maxInstances".formatted(nodeId));
		assertThat(maxInstances).containsExactly(9);

		// 처음 보고된 카드 모델은 이름 규칙으로 인스턴스 티어가 정해진다(RTX 30 → Entry)
		call(admin, get("/api/v1/admin/gpu-models"))
				.andExpect(jsonPath("$[?(@.name == 'NVIDIA GeForce RTX 3060')].ruleGrade.name").value(contains("Entry")));
		// 시험용 티어와 선택지(연산 상한을 쓰는 3,600MiB). 카드 모델을 그 티어에 넣는다
		int tierId = insertTestOption("flow.small", 3600, "2", gpuId);
		jdbcTemplate.update("UPDATE tier SET disk_quota_gb = 50, compute_mode = 'SHARE' WHERE id = ?", tierId);
		heartbeat(token, nodeId, "").andExpect(status().isNoContent());
		call(admin, post(NODES + "/{id}/open", nodeId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACTIVE"));

		// 다른 서버가 연결해 둔다. 이 장비에는 카드가 없다
		String other = JsonPath.read(connect("flow-machine-2", "flow-gpu2").andReturn().getResponse().getContentAsString(),
				"$.nodeToken");

		// 사용자가 만든 인스턴스는 그 티어의 자리가 있는 장비의 동기화에만 보인다. 사양에는 고정 uid가 있다
		int imageId = jdbcTemplate.queryForObject(
				"INSERT INTO image (name, kind, reference) VALUES ('flow 시험', 'RUNTIME', ?) RETURNING id", Integer.class,
				IMAGE);
		int instanceId = idOf(call(user, post(INSTANCES), "{\"tierId\": %d, \"imageId\": %d}".formatted(tierId, imageId))
				.andExpect(status().isCreated()));
		runner(token, get(SYNC))
				.andExpect(jsonPath("$.instances", hasSize(1)))
				.andExpect(jsonPath("$.instances[0].instanceId").value(instanceId))
				.andExpect(jsonPath("$.instances[0].status").value("REQUESTED"))
				.andExpect(jsonPath("$.instances[0].desired").value("RUNNING"))
				.andExpect(jsonPath("$.instances[0].placement").doesNotExist())
				.andExpect(jsonPath("$.instances[0].createdAt").exists())
				.andExpect(jsonPath("$.instances[0].spec.image").value(IMAGE))
				.andExpect(jsonPath("$.instances[0].spec.calibrationImage").doesNotExist())
				// 홈은 접속 이름마다 NAS에 하나이고 크기는 디스크 할당량이다
				.andExpect(jsonPath("$.instances[0].spec.home.name").value("flowuser1"))
				.andExpect(jsonPath("$.instances[0].spec.home.sizeGb").value(50))
				.andExpect(jsonPath("$.instances[0].spec.user.uid").value(10000 + userId("flowuser1")))
				// 사용자가 키를 등록하지 않았으므로 게이트웨이의 키만 있다
				.andExpect(jsonPath("$.instances[0].sshPublicKeys[0]").value(GATEWAY_PUBLIC_KEY))
				.andExpect(jsonPath("$.nodes[0].gpus[0].uuid").value("GPU-flow-1-0"))
				// 자리는 카드의 빈 메모리로 정한 값이다: 풀 11,891 ÷ 필요량(3,600 + 손실 192 + 여유분 96) = 3
				.andExpect(jsonPath("$.nodes[0].gpus[0].tiers[0].tierId").value(tierId))
				.andExpect(jsonPath("$.nodes[0].gpus[0].tiers[0].slots").value(3))
				.andExpect(jsonPath("$.nodes[0].gpus[0].tiers[0].used").value(0))
				.andExpect(jsonPath("$.instances[0].spec.whole").value(false))
				.andExpect(jsonPath("$.instances[0].spec.cardCount").value(1));
		runner(other, get(SYNC)).andExpect(jsonPath("$.instances", hasSize(0)));
		call(user, get("/api/v1/users/me/homes"))
				.andExpect(jsonPath("$[0].name").value("flowuser1"))
				.andExpect(jsonPath("$[0].sizeGb").value(50))
				.andExpect(jsonPath("$[0].inUse").value(true));
		call(user, delete("/api/v1/users/me/homes/flowuser1"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("HOME_IN_USE"));

		// 카드가 없는 장비는 선점할 수 없다
		report(other, instanceId, provisioning(0, null))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PLACEMENT_REFUSED"));

		// 선점: 메모리 제한값(가용 크기 + 손실), 연산 상한, 터널 포트를 받는다. 같은 보고가 다시 와도 같은 값이다
		String placed = report(token, instanceId, provisioning(0, "GPU-flow-1-0"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PROVISIONING"))
				.andExpect(jsonPath("$.desired").value("RUNNING"))
				.andExpect(jsonPath("$.vramLimitMib").value(3600 + 192))
				.andExpect(jsonPath("$.computeLimitPct").value(3888 * 100 / 11891))
				.andReturn().getResponse().getContentAsString();
		int tunnelPort = JsonPath.read(placed, "$.tunnelPort");
		assertThat(tunnelPort).isBetween(20000, 29999);
		// 노트북이 켜진 인스턴스(기본값)는 노트북 터널 포트도 받는다
		int notebookTunnelPort = JsonPath.read(placed, "$.notebookTunnelPort");
		assertThat(notebookTunnelPort).isBetween(30000, 39999);
		report(token, instanceId, provisioning(0, "GPU-flow-1-0"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tunnelPort").value(tunnelPort));
		// 이미 배치된 인스턴스: 같은 장비의 다른 카드도, 다른 장비도 409다. 다른 장비에는 상태 보고도 없는 인스턴스와 같다
		report(token, instanceId, provisioning(1, null))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_PLACED"));
		report(other, instanceId, provisioning(0, null))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_PLACED"));
		report(other, instanceId, "{\"status\": \"LOST\", \"endReason\": \"NODE_LOST\", \"occurredAt\": \"%s\"}"
				.formatted(Instant.now()))
				.andExpect(status().isNotFound());
		runner(token, get(SYNC))
				.andExpect(jsonPath("$.instances[0].placement.nodeId").value(nodeId))
				.andExpect(jsonPath("$.instances[0].placement.gpuIndex").value(0))
				.andExpect(jsonPath("$.instances[0].tunnelPort").value(tunnelPort))
				.andExpect(jsonPath("$.instances[0].notebookTunnelPort").value(notebookTunnelPort))
				.andExpect(jsonPath("$.instances[0].spec.notebook.basePath").value("/i/" + instanceId + "/"))
				.andExpect(jsonPath("$.instances[0].spec.vramLimitMib").value(3792))
				.andExpect(jsonPath("$.nodes[0].gpus[0].tiers[0].used").value(1));

		// Runner가 보고하지 않는 상태는 400이다
		report(token, instanceId, "{\"status\": \"STOPPING\", \"occurredAt\": \"%s\"}".formatted(Instant.now()))
				.andExpect(status().isBadRequest());

		// 실행: 사용자에게 접속 명령이 보인다. 하트비트의 사용량이 기록된다
		report(token, instanceId, "{\"status\": \"RUNNING\", \"accessInfo\": {\"sshHost\": \"127.0.0.1\", \"sshPort\": %d}, \"occurredAt\": \"%s\"}"
				.formatted(tunnelPort, Instant.now()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("RUNNING"));
		call(user, get(INSTANCES + "/{id}", instanceId))
				.andExpect(jsonPath("$.status").value("RUNNING"))
				.andExpect(jsonPath("$.sshCommand").value("ssh flowuser1@gpu.test.example"));
		heartbeat(token, nodeId, ", \"instances\": [{\"instanceId\": %d, \"usedMib\": 1500, \"peakMib\": 1700, \"homeUsedMib\": 120, \"homeTotalMib\": 50000}]"
				.formatted(instanceId)).andExpect(status().isNoContent());
		call(user, get("/api/v1/users/me/homes")).andExpect(jsonPath("$[0].usedMib").value(120));
		call(user, get(INSTANCES + "/{id}", instanceId))
				.andExpect(jsonPath("$.gpuMemory.usedMib").value(1500))
				.andExpect(jsonPath("$.gpuMemory.peakMib").value(1700));
		call(admin, get("/api/v1/admin/instances")).andExpect(jsonPath("$.content[0].gpuMemory.usedMib").value(1500));
		// 자동 업데이트는 활성 인스턴스가 있는 동안에는 허락되지 않는다
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"REQUEST\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.granted").value(false));
		assertThat(jdbcTemplate.queryForObject("SELECT vram_used_mib FROM instance WHERE id = ?", Integer.class,
				instanceId)).isEqualTo(1500);

		// 종료: 사용자의 종료 요청 → 동기화의 desired가 STOPPED → Runner가 종료를 보고
		call(user, delete(INSTANCES + "/{id}", instanceId)).andExpect(status().isAccepted());
		runner(token, get(SYNC))
				.andExpect(jsonPath("$.instances[0].status").value("STOPPING"))
				.andExpect(jsonPath("$.instances[0].desired").value("STOPPED"))
				.andExpect(jsonPath("$.instances[0].stopReason").value("USER_STOP"));
		report(token, instanceId, "{\"status\": \"STOPPED\", \"endReason\": \"USER_STOP\", \"exitCode\": 0, \"occurredAt\": \"%s\"}"
				.formatted(Instant.now()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("STOPPED"))
				.andExpect(jsonPath("$.desired").value("STOPPED"));
		runner(token, get(SYNC)).andExpect(jsonPath("$.instances", hasSize(0)));
		// 끝난 인스턴스에 실행 보고가 다시 오면 허용되지 않는 전이다
		report(token, instanceId, "{\"status\": \"RUNNING\", \"accessInfo\": {\"sshPort\": 1}, \"occurredAt\": \"%s\"}"
				.formatted(Instant.now()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));

		// 자동 업데이트: 간격과 승인한 릴리스가 동기화에 실리고, 비어 있는 장비는 허락받는다
		String sha = "b".repeat(64);
		String bundle = "https://github.com/CAPS-DGU/gpu-server-management/releases/download/v9.9.9/tfx-runner-v9.9.9-linux-amd64.tar.gz";
		call(admin, put("/api/v1/admin/node-updates/interval"), "{\"intervalHours\": 24}")
				.andExpect(jsonPath("$.intervalHours").value(24));
		call(admin, post("/api/v1/admin/node-updates/approved"),
				"{\"version\": \"v9.9.9\", \"bundleUrl\": \"https://example.com/tfx-runner.tar.gz\", \"sha256\": \"%s\"}".formatted(sha))
				.andExpect(status().isBadRequest());
		call(admin, post("/api/v1/admin/node-updates/approved"),
				"{\"version\": \"v9.9.9\", \"bundleUrl\": \"%s\", \"sha256\": \"%s\"}".formatted(bundle, sha))
				.andExpect(jsonPath("$.approved.version").value("v9.9.9"));
		runner(token, get(SYNC))
				.andExpect(jsonPath("$.update.intervalHours").value(24))
				.andExpect(jsonPath("$.update.runnerVersion").value("v9.9.9"))
				.andExpect(jsonPath("$.update.bundleUrl").value(bundle))
				.andExpect(jsonPath("$.update.bundleSha256").value(sha));
		// 다른 장비의 토큰으로는 보고할 수 없다
		runner(other, post(UPDATE, nodeId), "{\"phase\": \"REQUEST\"}").andExpect(status().isNotFound());
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"REQUEST\", \"runnerVersion\": \"v9.9.8\"}")
				.andExpect(jsonPath("$.granted").value(true));
		assertThat(jdbcTemplate.queryForObject("SELECT update_state FROM node WHERE id = ?", String.class, nodeId))
				.isEqualTo("UPDATING");
		// 허락받은 동안에는 이 장비에 인스턴스를 배치할 수 없다
		int waiting = jdbcTemplate.queryForObject("SELECT count(*) FROM instance WHERE status = 'REQUESTED'", Integer.class);
		assertThat(waiting).isZero();
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"FINISHED\", \"runnerVersion\": \"v9.9.9\"}")
				.andExpect(jsonPath("$.granted").value(true));
		assertThat(jdbcTemplate.queryForMap("SELECT update_state, runner_version, last_update_at FROM node WHERE id = ?", nodeId))
				.containsEntry("update_state", null)
				.containsEntry("runner_version", "v9.9.9")
				.doesNotContainEntry("last_update_at", null);
		// 마쳤지만 볼 일이 남으면(재부팅을 미룸) 그 말이 장비에 남고, 장비는 막히지 않는다
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"REQUEST\"}").andExpect(jsonPath("$.granted").value(true));
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"FINISHED\", \"message\": \"reboot held back: no NVIDIA module\"}")
				.andExpect(status().isOk());
		assertThat(jdbcTemplate.queryForMap("SELECT update_state, update_message FROM node WHERE id = ?", nodeId))
				.containsEntry("update_state", null)
				.containsEntry("update_message", "reboot held back: no NVIDIA module");
		// 아무것도 바꾸지 못하고 그만두면 막지 않고, 마지막 업데이트 시각도 그대로다
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"REQUEST\"}").andExpect(jsonPath("$.granted").value(true));
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"ABORTED\", \"message\": \"sha256 mismatch\"}")
				.andExpect(status().isOk());
		assertThat(jdbcTemplate.queryForObject("SELECT update_state FROM node WHERE id = ?", String.class, nodeId)).isNull();
		// 진행 중인 업데이트는 2시간 안에는 관리자가 해제할 수 없다
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"REQUEST\"}").andExpect(jsonPath("$.granted").value(true));
		call(admin, post("/api/v1/admin/nodes/{id}/update/clear", nodeId)).andExpect(status().isConflict());
		// 점검에 실패하면 관리자가 해제할 때까지 막혀 있다
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"FAILED\", \"message\": \"GPU 1장이 보이지 않습니다\"}")
				.andExpect(status().isOk());
		call(admin, get("/api/v1/admin/nodes"))
				.andExpect(jsonPath("$[?(@.id == %d)].updateState".formatted(nodeId)).value("FAILED"))
				.andExpect(jsonPath("$[?(@.id == %d)].updateMessage".formatted(nodeId)).value("GPU 1장이 보이지 않습니다"));
		// 실패한 장비는 관리자가 해제하기 전에는 다시 업데이트를 허락받지 못한다
		runner(token, post(UPDATE, nodeId), "{\"phase\": \"REQUEST\"}").andExpect(jsonPath("$.granted").value(false));
		call(admin, post("/api/v1/admin/nodes/{id}/update/clear", nodeId)).andExpect(status().isOk());
		assertThat(jdbcTemplate.queryForObject("SELECT update_state FROM node WHERE id = ?", String.class, nodeId)).isNull();
		call(admin, post("/api/v1/admin/nodes/{id}/update/clear", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
		call(admin, delete("/api/v1/admin/node-updates/approved")).andExpect(jsonPath("$.approved").doesNotExist());
	}

	@Test
	@DisplayName("공용 토큰은 연결 보고에만 쓰인다. 장비별 토큰을 초기화하면 이전 토큰은 401이 되고, 다음 연결 보고가 새 토큰을 준다")
	void nodeTokenLifecycle() throws Exception {
		insertUser("flowadmin2", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("flowadmin2", PASSWORD));
		String body = connect("flow-machine-3", "flow-gpu3").andReturn().getResponse().getContentAsString();
		int nodeId = JsonPath.read(body, "$.nodeId");
		String token = JsonPath.read(body, "$.nodeToken");

		mockMvc.perform(get(SYNC).header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(json(post(CONNECT), connectBody("flow-machine-3", "flow-gpu3"))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isUnauthorized());
		runner(token, get(SYNC)).andExpect(status().isOk());

		call(admin, post(NODES + "/{id}/token/revoke", nodeId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tokenIssuedAt").doesNotExist());
		runner(token, get(SYNC)).andExpect(status().isUnauthorized());
		String renewed = JsonPath.read(connect("flow-machine-3", "flow-gpu3")
				.andExpect(jsonPath("$.nodeId").value(nodeId))
				.andReturn().getResponse().getContentAsString(), "$.nodeToken");
		assertThat(renewed).isNotEqualTo(token);
		runner(renewed, get(SYNC)).andExpect(status().isOk());
	}

	@Test
	@DisplayName("측정 결과는 자기 장비의, 측정 중인 장비에만 보낼 수 있다. 하트비트의 카드 상태는 동기화와 장비 화면에 나타난다")
	void calibrationScopeAndCardState() throws Exception {
		insertUser("flowadmin3", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("flowadmin3", PASSWORD));
		String body = connect("flow-machine-4", "flow-gpu4").andReturn().getResponse().getContentAsString();
		int nodeId = JsonPath.read(body, "$.nodeId");
		String token = JsonPath.read(body, "$.nodeToken");
		String other = JsonPath.read(connect("flow-machine-5", "flow-gpu5").andReturn().getResponse().getContentAsString(),
				"$.nodeToken");

		// 등록 대기 장비는 측정 결과를 받지 않는다
		runner(token, post("/internal/runner/nodes/{id}/calibration", nodeId), calibration("GPU-flow-4-0"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
		call(admin, post(NODES + "/{id}/register", nodeId), "{\"name\": \"flow-gpu4\"}").andExpect(status().isOk());
		// 다른 장비의 토큰으로는 보낼 수 없다
		runner(other, post("/internal/runner/nodes/{id}/calibration", nodeId), calibration("GPU-flow-4-0"))
				.andExpect(status().isNotFound());
		// 성공한 보고에는 카드가 있어야 한다
		runner(token, post("/internal/runner/nodes/{id}/calibration", nodeId), "{\"success\": true}")
				.andExpect(status().isBadRequest());
		runner(token, post("/internal/runner/nodes/{id}/calibration", nodeId), calibration("GPU-flow-4-0"))
				.andExpect(status().isOk());

		heartbeat(token, nodeId, ", \"cards\": [{\"index\": 0, \"uuid\": \"GPU-flow-4-0\", \"available\": false, \"reason\": \"EXTERNAL_PROCESS\"}]")
				.andExpect(status().isNoContent());
		runner(token, get(SYNC)).andExpect(jsonPath("$.nodes[0].gpus[0].unavailableReason").value("EXTERNAL_PROCESS"));
		String nodes = call(admin, get(NODES)).andReturn().getResponse().getContentAsString();
		List<String> reasons = JsonPath.read(nodes, "$[?(@.id == %d)].gpus[0].unavailableReason".formatted(nodeId));
		assertThat(reasons).containsExactly("EXTERNAL_PROCESS");
		heartbeat(token, nodeId, ", \"cards\": [{\"index\": 0, \"available\": true}]").andExpect(status().isNoContent());
		runner(token, get(SYNC)).andExpect(jsonPath("$.nodes[0].gpus[0].unavailableReason").doesNotExist());

		// 실패 보고는 측정 실패로 바꾼다
		call(admin, post(NODES + "/{id}/calibrate", nodeId)).andExpect(status().isAccepted());
		runner(token, post("/internal/runner/nodes/{id}/calibration", nodeId),
				"{\"success\": false, \"error\": \"external process on GPU 0\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CALIBRATION_FAILED"));
	}

	// ── 도우미 ──

	private ResultActions connect(String machineId, String hostname) throws Exception {
		return mockMvc.perform(json(post(CONNECT), connectBody(machineId, hostname))
				.header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)));
	}

	private static java.util.Map<String, Object> connectBody(String machineId, String hostname) {
		return java.util.Map.of("machineId", machineId, "hostname", hostname, "address", "192.168.0.21",
				"driverVersion", "580.178.04", "cpuCores", 8, "ramMib", 15872, "diskGb", 98,
				"gpus", List.of(java.util.Map.of("index", 0, "uuid", "GPU-" + machineId, "model", "NVIDIA GeForce RTX 3060",
						"totalMib", 12288)));
	}

	private static String calibration(String uuid) {
		return """
				{"success": true, "durationSec": 75, "driverVersion": "580.178.04", "cpuCores": 8, "ramMib": 15872,
				 "diskGb": 98, "recommendedMaxInstances": 9,
				 "gpus": [{"index": 0, "uuid": "%s", "model": "NVIDIA GeForce RTX 3060", "totalMib": 12288,
				           "poolMib": 11891, "contextMib": 104, "lossMib": 192, "overshootMib": 40}]}""".formatted(uuid);
	}

	private static String provisioning(int gpuIndex, String uuid) {
		return "{\"status\": \"PROVISIONING\", \"gpuIndex\": %d%s, \"occurredAt\": \"%s\"}".formatted(gpuIndex,
				uuid == null ? "" : ", \"gpuUuid\": \"" + uuid + "\"", Instant.now());
	}

	private ResultActions heartbeat(String token, int nodeId, String extra) throws Exception {
		return runner(token, post(HEARTBEAT), "{\"sentAt\": \"%s\", \"nodes\": [{\"nodeId\": %d, \"reachable\": true%s}]}"
				.formatted(Instant.now(), nodeId, extra));
	}

	private ResultActions report(String token, int instanceId, String body) throws Exception {
		return runner(token, post("/internal/runner/instances/{id}/status", instanceId), body);
	}

	private ResultActions runner(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions runner(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return runner(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static int idOf(ResultActions created) throws Exception {
		return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
	}
}
