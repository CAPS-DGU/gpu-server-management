package CAPS.CAPS_GPU_Server_Manage.tier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

import CAPS.CAPS_GPU_Server_Manage.global.security.NodeTokens;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 인스턴스 티어와 VRAM 선택지, 빈 메모리에 따른 배치를 실제 PostgreSQL에서 확인한다.
 * 테이블은 여러 테스트가 함께 사용하므로, 테스트마다 자기가 만든 티어, 선택지, 카드의 id로만 확인한다.
 * 숫자는 실제 카드의 측정값을 따른다(RTX A6000: 총 49,140, 풀 48,538, 손실 416, 여유분 64).
 */
class TierIntegrationTest extends IntegrationTestSupport {

	private static final String TIERS = "/api/v1/tiers";
	private static final String ADMIN_TIERS = "/api/v1/admin/tiers";
	private static final String INSTANCE_TIERS = "/api/v1/admin/instance-tiers";
	private static final String MODELS = "/api/v1/admin/gpu-models";
	private static final String ADMIN_GPUS = "/api/v1/admin/gpus";

	@Test
	@DisplayName("여섯 티어(Mini~Heavy)와 VRAM 선택지가 시연용 요율로 들어 있다")
	void seededCatalogue() throws Exception {
		insertUser("tieradmin1", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("tieradmin1", PASSWORD));
		String body = call(admin, get(INSTANCE_TIERS)).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		List<String> names = JsonPath.read(body, "$[?(@.rank < 50)].name");
		assertThat(names).containsSubsequence("Mini", "Entry", "Standard", "Plus", "Pro", "Heavy");
		List<String> entry = JsonPath.read(body, "$[?(@.name == 'Entry')].options[*].name");
		assertThat(entry).containsExactly("Entry 4 GB", "Entry 6 GB", "Entry 12 GB", "Entry 24 GB");
		List<Object> proPrice = JsonPath.read(body, "$[?(@.name == 'Pro')].options[?(@.cardCount == 2)].creditPerHour");
		assertThat(proPrice).hasSize(1);
		assertThat(Double.parseDouble(proPrice.get(0).toString())).isEqualTo(28.8);
		List<String> rules = JsonPath.read(body, "$[?(@.name == 'Heavy')].modelRules");
		assertThat(rules).containsExactly("A100, H100, H200");
	}

	@Test
	@DisplayName("티어를 만들고 바꾸면 규칙에 맞는 카드 모델이 들어오고, 선택지의 이름과 요율이 따라 바뀐다. 직접 정한 모델은 규칙을 따르지 않는다")
	void tiersRulesAndModels() throws Exception {
		insertUser("tieradmin2", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("tieradmin2", PASSWORD));
		int model = insertGpuModel("TESTCARD Q9000", 24576, 300, 64);

		int tier = idOf(call(admin, post(INSTANCE_TIERS), """
				{"name": "Lab Q", "rank": 60, "description": "Test cards", "creditPerGibHour": 0.5, "modelRules": "testcard q"}""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.offered").value(true))
				.andExpect(jsonPath("$.models[*].name").value(contains("TESTCARD Q9000")))
				.andExpect(jsonPath("$.models[0].manual").value(false))
				.andExpect(jsonPath("$.models[0].nominalGib").value(24)));
		call(admin, post(INSTANCE_TIERS), """
				{"name": "Lab Q", "rank": 61, "creditPerGibHour": 1}""").andExpect(status().isBadRequest());

		// 선택지: 이름과 요율은 티어에서 정해진다. 나눠 쓰는 선택지는 카드가 한 장이다
		int slice = idOf(call(admin, post(ADMIN_TIERS), """
				{"gradeId": %d, "kind": "SLICE", "vramGib": 6, "cardCount": 3, "diskQuotaGb": 30}""".formatted(tier))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value("Lab Q 6 GB"))
				.andExpect(jsonPath("$.cardCount").value(1))
				.andExpect(jsonPath("$.usableMib").value(6144))
				.andExpect(jsonPath("$.creditPerHour").value(3.0))
				.andExpect(jsonPath("$.computeMode").value("UNLIMITED"))
				.andExpect(jsonPath("$.state").value("UNAVAILABLE")));
		int pair = idOf(call(admin, post(ADMIN_TIERS), """
				{"gradeId": %d, "kind": "WHOLE", "vramGib": 24, "cardCount": 2, "diskQuotaGb": 30}""".formatted(tier))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value("Lab Q 2 × 24 GB"))
				.andExpect(jsonPath("$.creditPerHour").value(24.0)));
		call(admin, post(ADMIN_TIERS), """
				{"gradeId": %d, "kind": "SLICE", "vramGib": 6, "diskQuotaGb": 30}""".formatted(tier))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TIER_NAME_DUPLICATED"));
		call(admin, post(ADMIN_TIERS), """
				{"gradeId": %d, "kind": "SLICE", "vramGib": 0, "diskQuotaGb": 30}""".formatted(tier))
				.andExpect(status().isBadRequest());
		call(admin, patch(ADMIN_TIERS + "/{id}", slice), """
				{"practice": true, "diskQuotaGb": 40}""")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.practice").value(true))
				.andExpect(jsonPath("$.diskQuotaGb").value(40));

		// 이름과 요율을 바꾸면 선택지가 따라 바뀐다
		call(admin, patch(INSTANCE_TIERS + "/{id}", tier), """
				{"name": "Lab R", "rank": 60, "creditPerGibHour": 0.25, "offered": false, "modelRules": "testcard q"}""")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.offered").value(false))
				.andExpect(jsonPath("$.options[*].name").value(contains("Lab R 6 GB", "Lab R 2 × 24 GB")))
				.andExpect(jsonPath("$.options[*].creditPerHour").value(contains(1.5, 12.0)));

		// 관리자가 직접 정하면(티어 없음) 규칙을 바꿔도 그대로이고, 규칙으로 되돌릴 수 있다
		call(admin, put(MODELS + "/{id}/tier", model), "{\"gradeId\": null}").andExpect(status().isNoContent());
		call(admin, get(MODELS))
				.andExpect(jsonPath("$[?(@.id == " + model + ")].grade").value(contains((Object) null)))
				.andExpect(jsonPath("$[?(@.id == " + model + ")].manual").value(contains(true)))
				.andExpect(jsonPath("$[?(@.id == " + model + ")].ruleGrade.id").value(contains(tier)));
		call(admin, patch(INSTANCE_TIERS + "/{id}", tier), """
				{"name": "Lab R", "rank": 60, "creditPerGibHour": 0.25, "modelRules": "testcard"}""").andExpect(status().isOk());
		call(admin, get(MODELS)).andExpect(jsonPath("$[?(@.id == " + model + ")].grade").value(contains((Object) null)));
		call(admin, put(MODELS + "/{id}/tier", model), "{\"auto\": true}").andExpect(status().isNoContent());
		call(admin, get(MODELS))
				.andExpect(jsonPath("$[?(@.id == " + model + ")].grade.id").value(contains(tier)))
				.andExpect(jsonPath("$[?(@.id == " + model + ")].manual").value(contains(false)));

		// 선택지가 있는 티어는 지울 수 없다. 쓴 적이 없는 선택지는 지울 수 있다
		call(admin, delete(INSTANCE_TIERS + "/{id}", tier))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INSTANCE_TIER_IN_USE"));
		call(admin, delete(ADMIN_TIERS + "/{id}", slice)).andExpect(status().isNoContent());
		call(admin, delete(ADMIN_TIERS + "/{id}", pair)).andExpect(status().isNoContent());
		call(admin, delete(INSTANCE_TIERS + "/{id}", tier)).andExpect(status().isNoContent());
		call(admin, get(MODELS)).andExpect(jsonPath("$[?(@.id == " + model + ")].grade").value(contains((Object) null)));
	}

	@Test
	@DisplayName("생성 화면: 티어마다 선택지의 상태와 놓일 카드가 보이고, 자리가 차면 FULL, 받을 서버가 점검 중이면 MAINTENANCE, 아예 없으면 UNAVAILABLE이다")
	void userMenu() throws Exception {
		insertUser("tieradmin3", "ADMIN", "ACTIVE", false);
		insertUser("tieruser3", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("tieradmin3", PASSWORD));
		String user = accessToken(login("tieruser3", PASSWORD));
		int node = insertNode("tier-menu", "ACTIVE", null, 8);
		int gpu = insertGpu(node, insertGpuModel("MENUCARD 8G", 8192, 224, 64), 0, 7784);
		int tier = idOf(call(admin, post(INSTANCE_TIERS), """
				{"name": "Menu", "rank": 70, "creditPerGibHour": 0.2, "modelRules": "MENUCARD"}""").andExpect(status().isCreated()));
		int two = option(admin, tier, "SLICE", 2, 1);
		int eight = option(admin, tier, "WHOLE", 8, 1);
		int sixteen = option(admin, tier, "WHOLE", 16, 1);
		String path = "$.tiers[?(@.id == " + tier + ")]";

		call(user, get(TIERS))
				.andExpect(jsonPath(path + ".state").value(contains("AVAILABLE")))
				.andExpect(jsonPath(path + ".options[*].id").value(contains(two, eight, sixteen)))
				.andExpect(jsonPath(path + ".options[*].state").value(contains("AVAILABLE", "AVAILABLE", "UNAVAILABLE")))
				// 풀 7,784 ÷ (2,048 + 224 + 64) = 3
				.andExpect(jsonPath(path + ".options[0].room").value(contains(3)))
				.andExpect(jsonPath(path + ".options[0].hint.model").value(contains("MENUCARD 8G")))
				.andExpect(jsonPath(path + ".options[0].hint.shared").value(contains(true)))
				.andExpect(jsonPath(path + ".options[1].hint.shared").value(contains(false)))
				// 실행 시간 제한을 보내지 않으면 나눠 쓰는 선택지는 4시간, 통째로 쓰는 선택지는 제한 없음
				.andExpect(jsonPath(path + ".options[0].runTimeLimitHours").value(contains(4)))
				.andExpect(jsonPath(path + ".options[1].runTimeLimitHours").value(contains((Object) null)))
				.andExpect(jsonPath(path + ".options[2].hint").value(contains((Object) null)));

		// 나눠 쓰는 인스턴스가 하나 있으면 통째로 쓰는 선택지는 자리가 없다(FULL)
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES ('tier 시험', 'RUNTIME', 'registry.test.example/tier:1') RETURNING id", Integer.class);
		jdbcTemplate.update("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, ssh_username, status, usable_mib, "
				+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) "
				+ "VALUES (?, ?, ?, ?, 'tieruser3', 'RUNNING', 2048, 2272, 0.4, 20, 'x', now())", userId("tieruser3"), two,
				imageId, gpu);
		call(user, get(TIERS))
				.andExpect(jsonPath(path + ".options[*].state").value(contains("AVAILABLE", "FULL", "UNAVAILABLE")))
				.andExpect(jsonPath(path + ".options[0].room").value(contains(2)));
		call(user, post("/api/v1/instances"), "{\"tierId\": %d, \"imageId\": %d, \"name\": \"w\"}".formatted(eight, imageId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NO_CAPACITY"));
		call(admin, get(ADMIN_GPUS).param("nodeId", String.valueOf(node)))
				.andExpect(jsonPath("$[0].usedMib").value(2336))
				.andExpect(jsonPath("$[0].freeMib").value(7784 - 2336))
				.andExpect(jsonPath("$[0].options[*].room").value(contains(2, 0, 0)));

		// 받을 서버가 보고가 끊겼거나 업데이트 중이면 MAINTENANCE이고, 만들려고 하면 자리가 없다는 말 대신 서버 점검이라고 알린다
		setHeartbeatSecondsAgo(node, 3600);
		call(user, get(TIERS))
				.andExpect(jsonPath(path + ".state").value(contains("MAINTENANCE")))
				.andExpect(jsonPath(path + ".options[0].state").value(contains("MAINTENANCE")));
		setHeartbeatSecondsAgo(node, 0);
		jdbcTemplate.update("UPDATE node SET update_state = 'UPDATING', update_started_at = now() WHERE id = ?", node);
		call(user, get(TIERS)).andExpect(jsonPath(path + ".options[0].state").value(contains("MAINTENANCE")));
		call(user, post("/api/v1/instances"), "{\"tierId\": %d, \"imageId\": %d, \"name\": \"m\"}".formatted(two, imageId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SERVER_MAINTENANCE"));
		jdbcTemplate.update("UPDATE node SET update_state = NULL, update_started_at = NULL WHERE id = ?", node);
		call(user, get(TIERS)).andExpect(jsonPath(path + ".options[0].state").value(contains("AVAILABLE")));

		// 티어를 제공하지 않으면 UNAVAILABLE이고 만들 수 없다
		call(admin, patch(INSTANCE_TIERS + "/{id}", tier), """
				{"name": "Menu", "rank": 70, "creditPerGibHour": 0.2, "offered": false, "modelRules": "MENUCARD"}""")
				.andExpect(status().isOk());
		call(user, get(TIERS))
				.andExpect(jsonPath(path + ".state").value(contains("UNAVAILABLE")))
				.andExpect(jsonPath(path + ".options[0].state").value(contains("UNAVAILABLE")));
		call(user, post("/api/v1/instances"), "{\"tierId\": %d, \"imageId\": %d, \"name\": \"s\"}".formatted(two, imageId))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("TIER_NOT_ALLOWED"));

		// 쓴 적이 있는 선택지는 지울 수 없다
		call(admin, delete(ADMIN_TIERS + "/{id}", two))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TIER_IN_USE"));
	}

	@Test
	@DisplayName("수강생에게는 실습 선택지만 보이고, 실습 선택지가 없는 티어는 보이지 않는다")
	void studentsSeePracticeOnly() throws Exception {
		insertUser("tieradmin4", "ADMIN", "ACTIVE", false);
		insertUser("tierstudent4", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("tieradmin4", PASSWORD));
		String student = accessToken(login("tierstudent4", PASSWORD));
		int tier = idOf(call(admin, post(INSTANCE_TIERS), """
				{"name": "Practice T", "rank": 71, "creditPerGibHour": 0.2, "modelRules": ""}""").andExpect(status().isCreated()));
		int noPractice = idOf(call(admin, post(INSTANCE_TIERS), """
				{"name": "Research T", "rank": 72, "creditPerGibHour": 0.2, "modelRules": ""}""").andExpect(status().isCreated()));
		int practice = option(admin, tier, "SLICE", 2, 1);
		call(admin, patch(ADMIN_TIERS + "/{id}", practice), "{\"practice\": true}").andExpect(status().isOk());
		int research = option(admin, tier, "SLICE", 4, 1);
		option(admin, noPractice, "SLICE", 4, 1);
		try {
			call(student, get(TIERS))
					.andExpect(jsonPath("$.tiers[?(@.id == " + tier + ")].options[*].id").value(contains(practice)))
					.andExpect(jsonPath("$.tiers[*].id").value(not(hasItem(noPractice))))
					.andExpect(jsonPath("$.tiers[*].options[*].id").value(not(hasItem(research))));
		} finally {
			// 다른 테스트의 수강생에게 미리 골라지는 선택지가 되지 않게 끈다
			jdbcTemplate.update("UPDATE tier SET enabled = FALSE WHERE id = ?", practice);
		}
	}

	@Test
	@DisplayName("카드 두 장을 통째로 쓰는 인스턴스: 빈 카드 두 장이 있는 장비에만 보이고, 두 장을 보고해야 배치되며 두 카드가 모두 찬다")
	void twoCardPlacement() throws Exception {
		insertUser("tieradmin5", "ADMIN", "ACTIVE", false);
		insertUser("tieruser5", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("tieradmin5", PASSWORD));
		String user = accessToken(login("tieruser5", PASSWORD));
		int node = insertNode("tier-pair", "ACTIVE", null, 8);
		String token = "tfxn_pair_" + Long.toHexString(System.nanoTime());
		jdbcTemplate.update("UPDATE node SET token_hash = ? WHERE id = ?", NodeTokens.hash(token), node);
		int model = insertGpuModel("PAIRCARD 48G", 49140, 416, 64);
		int gpu0 = insertGpu(node, model, 0, 48538);
		int gpu1 = insertGpu(node, model, 1, 48538);
		jdbcTemplate.update("UPDATE gpu SET uuid = 'GPU-pair-' || device_index WHERE id IN (?, ?)", gpu0, gpu1);
		int tier = idOf(call(admin, post(INSTANCE_TIERS), """
				{"name": "Pair", "rank": 73, "creditPerGibHour": 0.3, "modelRules": "PAIRCARD"}""").andExpect(status().isCreated()));
		int slice = option(admin, tier, "SLICE", 16, 1);
		int pair = option(admin, tier, "WHOLE", 48, 2);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES ('pair 시험', 'RUNTIME', 'registry.test.example/pair:1') RETURNING id", Integer.class);

		int instanceId = idOf(call(user, post("/api/v1/instances"),
				"{\"tierId\": %d, \"imageId\": %d, \"name\": \"big\"}".formatted(pair, imageId)).andExpect(status().isCreated()));
		runner(token, get("/internal/runner/sync"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + instanceId + ")].spec.whole").value(contains(true)))
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + instanceId + ")].spec.cardCount").value(contains(2)))
				.andExpect(jsonPath("$.nodes[0].gpus[0].tiers[?(@.tierId == " + pair + ")].slots").value(contains(1)))
				.andExpect(jsonPath("$.nodes[0].gpus[0].tiers[?(@.tierId == " + slice + ")].slots").value(contains(2)));

		// 카드 한 장만 보고하면 거절된다
		report(token, instanceId, provisioning(List.of(0), List.of("GPU-pair-0")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PLACEMENT_REFUSED"));
		report(token, instanceId, provisioning(List.of(0, 1), List.of("GPU-pair-0", "GPU-pair-1")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PROVISIONING"))
				// 통째로 쓰면 메모리 제한값은 풀에서 여유분을 뺀 값이고 연산 상한은 없다
				.andExpect(jsonPath("$.vramLimitMib").value(48538 - 64))
				.andExpect(jsonPath("$.computeLimitPct").doesNotExist());
		assertThat(jdbcTemplate.queryForList("SELECT gpu_id FROM instance_gpu WHERE instance_id = ?", Integer.class,
				instanceId)).containsExactly(gpu1);

		// 두 카드가 모두 찼다: 동기화의 배치에 두 카드가 있고, 나눠 쓰는 선택지도 놓을 자리가 없다
		runner(token, get("/internal/runner/sync"))
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + instanceId + ")].placement.gpuIndexes[*]")
						.value(contains(0, 1)))
				.andExpect(jsonPath("$.nodes[0].gpus[1].tiers[?(@.tierId == " + slice + ")].slots").value(contains(0)))
				.andExpect(jsonPath("$.nodes[0].gpus[1].tiers[?(@.tierId == " + pair + ")].used").value(contains(1)));
		call(admin, get(ADMIN_GPUS).param("nodeId", String.valueOf(node)))
				.andExpect(jsonPath("$[*].usedMib").value(contains(48538, 48538)))
				.andExpect(jsonPath("$[1].slices[0].whole").value(true))
				.andExpect(jsonPath("$[1].slices[0].cardCount").value(2));
		call(admin, get("/api/v1/admin/instances").param("nodeId", String.valueOf(node)))
				.andExpect(jsonPath("$.content[0].gpu.cardCount").value(2))
				.andExpect(jsonPath("$.content[0].tier.kind").value("WHOLE"))
				.andExpect(jsonPath("$.content[0].tier.instanceTier").value("Pair"));
		call(user, get(TIERS)).andExpect(jsonPath("$.tiers[?(@.id == " + tier + ")].options[*].state")
				.value(contains("FULL", "FULL")));
		call(user, get("/api/v1/instances/{id}", instanceId)).andExpect(jsonPath("$.stopsAt").doesNotExist());
	}

	// ── 도움 ──

	private int option(String admin, int tier, String kind, int vram, int cards) throws Exception {
		return idOf(call(admin, post(ADMIN_TIERS), """
				{"gradeId": %d, "kind": "%s", "vramGib": %d, "cardCount": %d, "diskQuotaGb": 20}""".formatted(tier, kind, vram, cards))
				.andExpect(status().isCreated()));
	}

	private static String provisioning(List<Integer> indexes, List<String> uuids) {
		return "{\"status\": \"PROVISIONING\", \"gpuIndex\": %d, \"gpuIndexes\": %s, \"gpuUuids\": [%s], \"occurredAt\": \"%s\"}"
				.formatted(indexes.get(0), indexes, String.join(", ", uuids.stream().map(u -> "\"" + u + "\"").toList()),
						Instant.now());
	}

	private ResultActions report(String token, int instanceId, String body) throws Exception {
		return runner(token, post("/internal/runner/instances/{id}/status", instanceId).contentType(MediaType.APPLICATION_JSON)
				.content(body));
	}

	private ResultActions runner(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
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
