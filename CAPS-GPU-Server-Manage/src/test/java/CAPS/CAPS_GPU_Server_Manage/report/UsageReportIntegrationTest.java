package CAPS.CAPS_GPU_Server_Manage.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import net.minidev.json.JSONArray;

class UsageReportIntegrationTest extends IntegrationTestSupport {

	private static final String USAGE = "/api/v1/admin/reports/usage";

	@Autowired
	private EventService eventService;

	@Autowired
	private NodeRepository nodeRepository;

	@Test
	@DisplayName("기간과 겹치는 실행 시간만 세고, 주인의 연구실과 반, 장비의 소유 연구실, 카드의 끊긴 시간, 시작하지 못한 요청을 돌려준다")
	void usageInsideThePeriod() throws Exception {
		insertUser("repadmin", "ADMIN", "ACTIVE", false);
		insertUser("repown", "RESEARCHER", "ACTIVE", false);
		insertUser("repstu", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("repadmin", PASSWORD));

		int ownerLab = insertLab("보고 시험 연구실");
		jdbcTemplate.update("UPDATE users SET lab_id = ? WHERE student_no = 'repown'", ownerLab);
		int roster = jdbcTemplate.queryForObject(
				"INSERT INTO roster (name, role) VALUES ('딥러닝 시험 반', 'STUDENT') RETURNING id", Integer.class);
		jdbcTemplate.update("INSERT INTO roster_entry (roster_id, student_no, used_by, used_at) VALUES (?, 'repstu', ?, now())",
				roster, userId("repstu"));

		int nodeId = insertNode("rep-a", "ACTIVE", ownerLab, 8);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 3060 (rep)", 12288, 200, 64), 0, 11264);
		// 9월부터 등록된 카드
		jdbcTemplate.update("UPDATE gpu SET created_at = '2026-09-01T00:00:00Z' WHERE id = ?", gpuId);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES ('보고 시험', 'RUNTIME', 'registry.test.example/rep:1') RETURNING id", Integer.class);
		int tier = JsonPath.read(call(admin, post("/api/v1/admin/tiers"),
				"{\"name\": \"rep.small\", \"usableMib\": 1664, \"diskQuotaGb\": 100, \"creditPerHour\": 4, \"gpuId\": %d, \"slots\": 4}"
						.formatted(gpuId))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");

		// 10월 10일(UTC) 2시간 실행: 전부 기간 안
		int inside = insertRun("repown", tier, imageId, gpuId, "in", "'2026-10-10T01:00:00Z'", "'2026-10-10T03:00:00Z'", "STOPPED");
		// 기간 시작(10월 1일 00:00 서울 = 9월 30일 15:00 UTC) 1시간 전에 시작해 1시간 뒤에 끝남: 1시간만 센다
		int straddle = insertRun("repstu", tier, imageId, gpuId, "edge", "'2026-09-30T14:00:00Z'", "'2026-09-30T16:00:00Z'", "STOPPED");
		// 기간 전에 끝남: 빠진다
		int before = insertRun("repstu", tier, imageId, gpuId, "old", "'2026-09-20T00:00:00Z'", "'2026-09-20T05:00:00Z'", "STOPPED");
		// 빈 자리가 없어 시작하지 못함
		jdbcTemplate.update("INSERT INTO instance (user_id, tier_id, image_id, name, ssh_username, status, usable_mib, "
				+ "credit_per_hour, disk_quota_gb, image_reference, created_at, ended_at) VALUES (?, ?, ?, 'no', 'repown-no', "
				+ "'REJECTED', 1664, 4, 100, 'registry.test.example/rep:1', '2026-10-15T00:00:00Z', '2026-10-15T00:00:05Z')",
				userId("repown"), tier, imageId);

		// 10월 10일 00:00에 마지막으로 보고하고 끊겼다가 06:00에 재개: 6시간
		jdbcTemplate.update("INSERT INTO event (type, severity, node_id, message, payload, created_at) VALUES ('NODE_OFFLINE', "
				+ "'CRITICAL', ?, '끊김', '{\"lastHeartbeatAt\":\"2026-10-10T00:00:00Z\",\"offlineSeconds\":90}', "
				+ "'2026-10-10T00:01:30Z')", nodeId);
		jdbcTemplate.update("INSERT INTO event (type, severity, node_id, message, created_at) VALUES ('NODE_ONLINE', "
				+ "'INFO', ?, '재개', '2026-10-10T06:00:00Z')", nodeId);

		String body = call(admin, get(USAGE).param("from", "2026-10-01").param("to", "2026-10-31"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.periodStart").value("2026-09-30T15:00:00Z"))
				.andExpect(jsonPath("$.periodEnd").value("2026-10-31T15:00:00Z"))
				.andReturn().getResponse().getContentAsString();

		assertThat(ids(body, "$.instances[*].id")).contains(inside, straddle).doesNotContain(before);
		String in = "$.instances[?(@.id == " + inside + ")]";
		assertThat(first(body, in + ".seconds")).isEqualTo(7200);
		assertThat(first(body, in + ".credits")).isEqualTo(8.0);
		assertThat(first(body, in + ".user.lab.name")).isEqualTo("보고 시험 연구실");
		assertThat(first(body, in + ".serverLab.name")).isEqualTo("보고 시험 연구실");
		assertThat(first(body, in + ".server.name")).isEqualTo("rep-a");
		assertThat(first(body, in + ".poolMib")).isEqualTo(11264);
		// 메모리 제한 1824 + 카드 모델의 여유분 64
		assertThat(first(body, in + ".debitMib")).isEqualTo(1888);
		String edge = "$.instances[?(@.id == " + straddle + ")]";
		assertThat(first(body, edge + ".seconds")).isEqualTo(3600);
		assertThat(first(body, edge + ".user.roster.name")).isEqualTo("딥러닝 시험 반");
		assertThat(first(body, edge + ".user.lab")).isNull();

		String card = "$.gpus[?(@.id == " + gpuId + ")]";
		assertThat(first(body, card + ".seconds")).isEqualTo(31 * 86400);
		assertThat(first(body, card + ".offlineSeconds")).isEqualTo(6 * 3600);
		assertThat(first(body, card + ".serverLab.name")).isEqualTo("보고 시험 연구실");
		assertThat(first(body, "$.notStarted[?(@.tier.id == " + tier + ")].count")).isEqualTo(1);
	}

	@Test
	@DisplayName("끊김 이벤트는 장비가 마지막으로 보고한 때부터 센다")
	void offlineCountsFromTheLastReport() throws Exception {
		insertUser("repadmin2", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("repadmin2", PASSWORD));
		int nodeId = insertNode("rep-b", "ACTIVE", null, 8);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 (rep)", 8191, 160, 64), 0, 7784);
		jdbcTemplate.update("UPDATE gpu SET created_at = now() - interval '3 hours' WHERE id = ?", gpuId);
		setHeartbeatSecondsAgo(nodeId, 7200);
		// 감시 작업이 남기는 것과 같은 이벤트(마지막 보고 시각이 payload에 있다)
		eventService.recordNodeOffline(nodeRepository.findById((long) nodeId).orElseThrow(), 90);

		String today = LocalDate.now(ZoneId.of("Asia/Seoul")).toString();
		String yesterday = LocalDate.now(ZoneId.of("Asia/Seoul")).minusDays(1).toString();
		String body = call(admin, get(USAGE).param("from", yesterday).param("to", today))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		Number offline = (Number) first(body, "$.gpus[?(@.id == " + gpuId + ")].offlineSeconds");
		assertThat(offline.longValue()).isBetween(7100L, 7300L);
	}

	@Test
	@DisplayName("기간이 거꾸로이거나 400일보다 길면 400, 관리자가 아니면 403")
	void validatesThePeriod() throws Exception {
		insertUser("repadmin3", "ADMIN", "ACTIVE", false);
		insertUser("repuser3", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("repadmin3", PASSWORD));
		String user = accessToken(login("repuser3", PASSWORD));
		call(admin, get(USAGE).param("from", "2026-10-31").param("to", "2026-10-01"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		call(admin, get(USAGE).param("from", "2025-01-01").param("to", "2026-10-01"))
				.andExpect(status().isBadRequest());
		call(user, get(USAGE).param("from", "2026-10-01").param("to", "2026-10-31"))
				.andExpect(status().isForbidden());
		// 아직 오지 않은 기간은 빈 보고서
		call(admin, get(USAGE).param("from", "2099-01-01").param("to", "2099-01-31"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.instances").isEmpty());
	}

	@Test
	@DisplayName("내 사용 내역에는 내 인스턴스만 나오고, 카드 용량과 거절 수는 없다")
	void myUsageShowsOnlyMine() throws Exception {
		insertUser("repadmin4", "ADMIN", "ACTIVE", false);
		insertUser("repmine", "RESEARCHER", "ACTIVE", false);
		insertUser("repother", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("repadmin4", PASSWORD));
		String mine = accessToken(login("repmine", PASSWORD));
		int nodeId = insertNode("rep-m", "ACTIVE", null, 8);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 카드 (rep-m)", 8191, 160, 64), 0, 7784);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES ('보고 시험 m', 'RUNTIME', 'registry.test.example/rep:1') RETURNING id", Integer.class);
		int tier = JsonPath.read(call(admin, post("/api/v1/admin/tiers"),
				"{\"name\": \"rep.m\", \"usableMib\": 1664, \"diskQuotaGb\": 100, \"creditPerHour\": 4, \"gpuId\": %d, \"slots\": 4}"
						.formatted(gpuId)).andReturn().getResponse().getContentAsString(), "$.id");
		int my = insertRun("repmine", tier, imageId, gpuId, "a", "'2026-10-05T01:00:00Z'", "'2026-10-05T02:00:00Z'", "STOPPED");
		int theirs = insertRun("repother", tier, imageId, gpuId, "b", "'2026-10-05T01:00:00Z'", "'2026-10-05T02:00:00Z'", "STOPPED");

		String body = call(mine, get("/api/v1/users/me/usage").param("from", "2026-10-01").param("to", "2026-10-31"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.gpus").isEmpty())
				.andExpect(jsonPath("$.notStarted").isEmpty())
				.andReturn().getResponse().getContentAsString();
		assertThat(ids(body, "$.instances[*].id")).containsExactly(my).doesNotContain(theirs);
		assertThat(first(body, "$.instances[?(@.id == " + my + ")].seconds")).isEqualTo(3600);
		call(mine, get("/api/v1/users/me/usage").param("from", "2026-10-31").param("to", "2026-10-01"))
				.andExpect(status().isBadRequest());
	}

	private int insertRun(String studentNo, int tierId, int imageId, int gpuId, String name, String startedAt,
			String endedAt, String status) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
						+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, created_at, started_at, ended_at) "
						+ "VALUES (?, ?, ?, ?, ?, ?, ?, 1664, 1824, 4, 100, 'registry.test.example/rep:1', " + startedAt + ", "
						+ startedAt + ", " + endedAt + ") RETURNING id",
				Integer.class, userId(studentNo), tierId, imageId, gpuId, name, studentNo + "-" + name, status);
	}

	private static Object first(String body, String path) {
		JSONArray values = JsonPath.read(body, path);
		assertThat(values).as(path).hasSize(1);
		return values.get(0);
	}

	private static java.util.List<Integer> ids(String body, String path) {
		return JsonPath.read(body, path);
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
