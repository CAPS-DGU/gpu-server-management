package CAPS.CAPS_GPU_Server_Manage.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 장비의 등록부터 운영 시작까지를 실제 PostgreSQL에서 확인한다.
 * 장비와 카드는 서버의 보고가 만드는데 보고 처리가 아직 구현되지 않아, 테스트에서 직접 넣는다.
 * 테이블은 여러 테스트가 함께 사용하므로, 테스트마다 자기가 만든 장비와 티어의 id로만 확인한다.
 */
class AdminNodeIntegrationTest extends IntegrationTestSupport {

	private static final String NODES = "/api/v1/admin/nodes";

	@Test
	@DisplayName("등록 대기 장비를 등록하고, 측정이 끝난 뒤 세 조건(자리를 지정한 카드, 자리가 풀을 초과하지 않는 카드, 온라인)을 만족해야 운영이 시작된다")
	void registerThenOpenNeedsThreeConditions() throws Exception {
		insertUser("nodeadmin1", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("nodeadmin1", PASSWORD));
		int labId = insertLab("장비 시험 연구실");
		int nodeId = insertNode("node-open-host", "DISCOVERED", null, null);
		insertNode("node-open-taken", "READY", null, 4);

		// 등록 대기 장비는 맨 위에 나오고, 소유 연구실과 카드가 비어 있다. 수정하거나 운영을 시작할 수 없다
		String listed = call(admin, get(NODES))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].status").value("DISCOVERED"))
				.andReturn().getResponse().getContentAsString();
		Map<String, Object> discovered = JsonPath.<List<Map<String, Object>>>read(listed,
				"$[?(@.id == " + nodeId + ")]").get(0);
		assertThat(discovered)
				.containsEntry("name", "node-open-host")
				.containsEntry("status", "DISCOVERED")
				.containsEntry("online", true)
				.containsEntry("lab", null)
				.containsEntry("registeredAt", null)
				.containsEntry("maxInstances", null)
				.containsEntry("gpus", List.of())
				.containsEntry("capacity", List.of());
		call(admin, patch(NODES + "/{id}", nodeId), "{\"maxInstances\": 3}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
		call(admin, post(NODES + "/{id}/open", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));

		// 등록: 다른 장비의 이름은 사용할 수 없고, 등록하면 측정 중이 된다. 두 번 등록할 수 없다
		call(admin, post(NODES + "/{id}/register", nodeId), "{\"name\": \"node-open-taken\"}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NODE_NAME_DUPLICATED"));
		call(admin, post(NODES + "/{id}/register", nodeId), "{\"name\": \"  node-open  \", \"labId\": " + labId + "}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("node-open"))
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.lab.id").value(labId))
				.andExpect(jsonPath("$.registeredAt").isNotEmpty())
				.andExpect(jsonPath("$.host").value("192.168.0.10"));
		call(admin, post(NODES + "/{id}/register", nodeId), "{\"name\": \"node-open\"}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
		call(admin, post(NODES + "/{id}/open", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
		// 연구실 목록의 장비 수에 반영된다
		call(admin, get("/api/v1/admin/labs"))
				.andExpect(jsonPath("$[?(@.id == " + labId + ")].nodeCount").value(contains(1)));

		// 측정이 끝난 상태로 만든다(측정 보고를 받았을 때의 처리를 대신한다): 운영 전이 되고 카드가 생긴다
		jdbcTemplate.update("UPDATE node SET status = 'READY', max_instances = 5, calibrated_at = now() WHERE id = ?",
				nodeId);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (open)", 8191, 160, 64), 0, 7784);

		// 조건 1: 인스턴스 티어에 든 카드가 없으면 시작할 수 없다(시험 모델의 이름은 어느 규칙에도 맞지 않는다)
		call(admin, post(NODES + "/{id}/open", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NODE_NOT_READY"))
				.andExpect(jsonPath("$.message").value(containsString("인스턴스 티어에 든 그래픽카드가 없습니다")));
		int grade = insertTestTier("open-tier", gpuId);
		int small = insertTestOption(grade, "open.small", 3648, "4", false);
		int micro = insertTestOption(grade, "open.micro", 1664, "2", false);

		// 조건 2: 보고가 끊겨 있으면 시작할 수 없다
		setHeartbeatSecondsAgo(nodeId, 60);
		call(admin, post(NODES + "/{id}/open", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NODE_NOT_READY"))
				.andExpect(jsonPath("$.message").value(containsString("보고가 끊겨")));
		assertThat(statusOf(nodeId)).isEqualTo("READY");
		setHeartbeatSecondsAgo(nodeId, 0);

		// 두 조건을 모두 만족하면 운영 중이 된다. 카드의 쓰고 있는 양과, 선택지마다 더 놓을 수 있는 수가 응답에 포함된다
		call(admin, post(NODES + "/{id}/open", nodeId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.online").value(true))
				.andExpect(jsonPath("$.maxInstances").value(5))
				.andExpect(jsonPath("$.activeInstances").value(0))
				.andExpect(jsonPath("$.gpus", hasSize(1)))
				.andExpect(jsonPath("$.gpus[0].poolMib").value(7784))
				.andExpect(jsonPath("$.gpus[0].lossMib").value(160))
				.andExpect(jsonPath("$.gpus[0].allocatedMib").value(0))
				.andExpect(jsonPath("$.gpus[0].freeMib").value(7784))
				.andExpect(jsonPath("$.gpus[0].model.grade.id").value(grade))
				// 풀 7,784MiB에 micro(필요량 1,888)는 넷, small(3,872)은 둘이 들어간다
				.andExpect(jsonPath("$.capacity[*].tierId").value(contains(micro, small)))
				.andExpect(jsonPath("$.capacity[*].total").value(contains(4, 2)))
				.andExpect(jsonPath("$.capacity[*].available").value(contains(4, 2)));
		call(admin, post(NODES + "/{id}/open", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
	}

	@Test
	@DisplayName("운영 중인 장비를 비우고, 비우기를 해제하고, 수정하고, 다시 측정할 수 있다. 인스턴스 이력이 있는 장비는 삭제할 수 없다")
	void stateChangesAndDelete() throws Exception {
		insertUser("nodeadmin2", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("nodeadmin2", PASSWORD));
		int nodeId = insertNode("node-life", "ACTIVE", null, 8);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (life)", 8191, 160, 64), 0, 7784);
		int tier = insertTestOption("life.small", 3648, "6", gpuId);

		// 비우기 ⇄ 해제. 현재 상태에서 할 수 없는 작업에는 409를 반환한다
		call(admin, post(NODES + "/{id}/resume", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
		call(admin, post(NODES + "/{id}/drain", nodeId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("DRAINING"));
		call(admin, post(NODES + "/{id}/drain", nodeId)).andExpect(status().isConflict());
		call(admin, post(NODES + "/{id}/resume", nodeId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ACTIVE"));

		// 수정: 보낸 필드만 바뀐다. 없는 연구실이면 404를 반환하고 아무것도 바뀌지 않는다
		call(admin, patch(NODES + "/{id}", nodeId), "{\"name\": \"node-life-2\", \"labId\": 999999}")
				.andExpect(status().isNotFound());
		call(admin, patch(NODES + "/{id}", nodeId), "{\"maxInstances\": 3}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("node-life"))
				.andExpect(jsonPath("$.maxInstances").value(3));
		call(admin, patch(NODES + "/{id}", nodeId), "{\"maxInstances\": 0}").andExpect(status().isBadRequest());

		// 재측정을 접수하면 측정 중이 되고, 그동안에는 다시 접수할 수 없다. 측정 중인 장비에는 놓을 자리가 없다
		call(admin, post(NODES + "/{id}/calibrate", nodeId))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.capacity[0].available").value(0));
		call(admin, post(NODES + "/{id}/calibrate", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));

		// 삭제: 카드에 배치됐던 인스턴스가 있으면 삭제할 수 없다. 장비와 카드가 그대로 남는다
		insertUser("nodeowner2", "RESEARCHER", "ACTIVE", false);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES ('장비 삭제 시험', 'RUNTIME', 'registry.test.example/n:1') RETURNING id", Integer.class);
		int instanceId = jdbcTemplate.queryForObject(
				"INSERT INTO instance (user_id, tier_id, image_id, gpu_id, ssh_username, status, usable_mib, "
						+ "credit_per_hour, disk_quota_gb, image_reference) "
						+ "VALUES (?, ?, ?, ?, 'nodeowner2', 'STOPPED', 3648, 6, 100, 'registry.test.example/n:1') RETURNING id",
				Integer.class, userId("nodeowner2"), tier, imageId, gpuId);
		int eventId = jdbcTemplate.queryForObject("INSERT INTO event (type, severity, node_id, message) "
				+ "VALUES ('NODE_CONNECTED', 'INFO', ?, '시험') RETURNING id", Integer.class, nodeId);
		call(admin, delete(NODES + "/{id}", nodeId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NODE_IN_USE"));
		assertThat(count("SELECT count(*) FROM gpu WHERE id = ?", gpuId)).isEqualTo(1);

		// 이력이 없으면 삭제된다. 카드는 함께 삭제되고, 이벤트는 남고 장비 컬럼만 비워진다
		jdbcTemplate.update("DELETE FROM instance WHERE id = ?", instanceId);
		call(admin, delete(NODES + "/{id}", nodeId)).andExpect(status().isNoContent());
		assertThat(count("SELECT count(*) FROM node WHERE id = ?", nodeId)).isZero();
		assertThat(count("SELECT count(*) FROM gpu WHERE id = ?", gpuId)).isZero();
		assertThat(count("SELECT count(*) FROM event WHERE id = ? AND node_id IS NULL", eventId)).isEqualTo(1);
		call(admin, delete(NODES + "/{id}", nodeId)).andExpect(status().isNotFound());

		// 등록 대기 장비는 언제든 삭제할 수 있다
		int unknown = insertNode("node-life-unknown", "DISCOVERED", null, null);
		call(admin, delete(NODES + "/{id}", unknown)).andExpect(status().isNoContent());
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String statusOf(int nodeId) {
		return jdbcTemplate.queryForObject("SELECT status FROM node WHERE id = ?", String.class, nodeId);
	}

	private int count(String sql, Object... args) {
		return jdbcTemplate.queryForObject(sql, Integer.class, args);
	}
}
