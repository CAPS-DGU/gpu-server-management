package CAPS.CAPS_GPU_Server_Manage.tier;

import static org.assertj.core.api.Assertions.assertThat;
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

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 그래픽카드 등급: 크기는 정한 등급의 카드에만 둘 수 있고(위 등급으로 넘기지 않음), 등급을 바꾸면 빈 자리는 빠진다 */
class GpuGradeIntegrationTest extends IntegrationTestSupport {

	@Test
	@DisplayName("작은 크기는 Workstation 카드에 둘 수 없고, 크기의 등급에서 빠진 카드의 빈 자리는 지워지며, 모델의 등급을 바꿀 때 충돌하면 거절한다")
	void gradesDecideWhereASizeRuns() throws Exception {
		insertUser("gradeadm", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("gradeadm", PASSWORD));
		int standard = grade(admin, "Std test", 1);
		int workstation = grade(admin, "WS test", 3);
		int smallModel = insertGpuModel("Grade RTX test", 12288, 200, 64);
		int bigModel = insertGpuModel("Grade A6000 test", 49152, 300, 64);
		modelGrade(admin, smallModel, standard).andExpect(status().isNoContent());
		modelGrade(admin, bigModel, workstation).andExpect(status().isNoContent());
		int node = insertNode("grade-node", "ACTIVE", null, 8);
		int small = insertGpu(node, smallModel, 0, 11800);
		int big = insertGpu(node, bigModel, 1, 48000);

		String created = mockMvc.perform(json(post("/api/v1/admin/tiers"), Map.of("name", "g.grade4", "usableMib", 4096,
				"diskQuotaGb", 20, "gradeIds", List.of(standard))).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.grades[0].name").value("Std test"))
				.andReturn().getResponse().getContentAsString();
		int tier = JsonPath.read(created, "$.id");

		seats(admin, small, tier, 2).andExpect(status().isOk());
		seats(admin, big, tier, 2).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GPU_GRADE_NOT_ALLOWED"));

		// 모델의 등급을 Workstation으로 바꾸면 이 모델 카드의 g.grade4 자리와 충돌한다
		modelGrade(admin, smallModel, workstation).andExpect(status().isConflict());

		// 크기의 등급을 Workstation으로 바꾸면 Standard 카드의 빈 자리는 지워진다
		mockMvc.perform(json(patch("/api/v1/admin/tiers/" + tier), Map.of("gradeIds", List.of(workstation)))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin))).andExpect(status().isOk());
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM gpu_tier WHERE tier_id = ?", Integer.class, tier)).isZero();
		seats(admin, big, tier, 2).andExpect(status().isOk());

		mockMvc.perform(get("/api/v1/admin/gpu-grades").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$[?(@.name == 'WS test')].models[0]").value(org.hamcrest.Matchers.contains("Grade A6000 test")))
				.andExpect(jsonPath("$[?(@.name == 'WS test')].sizes[0]").value(org.hamcrest.Matchers.contains("g.grade4")));
		// 크기가 쓰는 등급은 지울 수 없다
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/admin/gpu-grades/" + workstation)
				.header(HttpHeaders.AUTHORIZATION, bearer(admin))).andExpect(status().isBadRequest());
	}

	private int grade(String admin, String name, int rank) throws Exception {
		return JsonPath.read(mockMvc.perform(json(post("/api/v1/admin/gpu-grades"), Map.of("name", name, "rank", rank))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin))).andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private org.springframework.test.web.servlet.ResultActions modelGrade(String admin, int model, int grade) throws Exception {
		return mockMvc.perform(json(put("/api/v1/admin/gpu-models/" + model + "/grade"), Map.of("gradeId", grade))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)));
	}

	private org.springframework.test.web.servlet.ResultActions seats(String admin, int gpu, int tier, int slots) throws Exception {
		return mockMvc.perform(json(put("/api/v1/admin/gpus/" + gpu + "/tiers"), Map.of("tiers", List.of(Map.of("tierId", tier, "slots", slots))))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)));
	}
}
