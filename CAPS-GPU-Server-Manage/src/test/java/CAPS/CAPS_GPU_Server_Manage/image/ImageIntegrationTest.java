package CAPS.CAPS_GPU_Server_Manage.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 4단계(이미지·설정) 가운데 이미지의 기본 지정과 목록을 실제 PostgreSQL에서 확인한다.
 * 이미지 표는 테스트들이 함께 쓰므로, 테스트마다 자기가 만든 이미지의 id로만 확인한다.
 */
class ImageIntegrationTest extends IntegrationTestSupport {

	private static final String ADMIN_IMAGES = "/api/v1/admin/images";
	private static final String IMAGES = "/api/v1/images";

	@Test
	@DisplayName("기본 이미지를 바꾸면 전의 기본은 내려가고, 여럿이 동시에 바꿔도 기본은 하나다")
	void defaultStaysSingle() throws Exception {
		insertUser("imgadmin1", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("imgadmin1", PASSWORD));

		// 기본으로 만들면 전의 기본이 내려간다
		int first = idOf(create(admin, body("기본 시험 가", true, true))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.isDefault").value(true))
				.andExpect(jsonPath("$.default").doesNotExist())
				.andExpect(jsonPath("$.activeInstances").value(0)));
		int second = idOf(create(admin, body("기본 시험 나", true, true)).andExpect(status().isCreated()));
		assertThat(defaultImageIds()).containsExactly(second);

		// 고쳐서 기본으로 올려도 같다. 관리자 목록에서는 기본 이미지가 맨 위에 온다
		update(admin, first, "{\"isDefault\": true}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.isDefault").value(true));
		assertThat(defaultImageIds()).containsExactly(first);
		mockMvc.perform(get(ADMIN_IMAGES).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value(first))
				.andExpect(jsonPath("$[?(@.isDefault == true)].id").value(contains(first)));

		// 서로 다른 이미지를 동시에 기본으로 올린다. 차례로 처리되어 모두 성공하고 기본은 하나만 남는다
		List<Integer> candidates = new ArrayList<>(List.of(first, second));
		for (String name : List.of("기본 시험 다", "기본 시험 라", "기본 시험 마")) {
			candidates.add(idOf(create(admin, body(name, false, true)).andExpect(status().isCreated())));
		}
		ExecutorService pool = Executors.newFixedThreadPool(candidates.size());
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> responses = new ArrayList<>();
			for (int imageId : candidates) {
				responses.add(pool.submit(() -> {
					start.await();
					return update(admin, imageId, "{\"isDefault\": true}").andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			for (Future<Integer> response : responses) {
				assertThat(response.get()).isEqualTo(200);
			}
		} finally {
			pool.shutdownNow();
		}
		assertThat(defaultImageIds()).hasSize(1).isSubsetOf(candidates);
	}

	@Test
	@DisplayName("기본 이미지는 끄거나 내릴 수 없고, 다른 이미지를 기본으로 올린 뒤에는 끌 수 있다")
	void defaultCannotBeDisabledOrLowered() throws Exception {
		insertUser("imgadmin2", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("imgadmin2", PASSWORD));
		int image = idOf(create(admin, body("끄기 시험 가", true, true)).andExpect(status().isCreated()));

		update(admin, image, "{\"enabled\": false}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		update(admin, image, "{\"isDefault\": false}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		// 거절된 요청은 다른 칸도 바꾸지 않는다
		update(admin, image, "{\"name\": \"바뀌면 안 되는 이름\", \"enabled\": false}").andExpect(status().isBadRequest());
		assertThat(jdbcTemplate.queryForMap("SELECT name, is_default, enabled FROM image WHERE id = ?", image))
				.containsEntry("name", "끄기 시험 가")
				.containsEntry("is_default", true)
				.containsEntry("enabled", true);

		// 꺼 둔 채로는 기본이 될 수 없다
		create(admin, body("끄기 시험 나", true, false))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		int other = idOf(create(admin, body("끄기 시험 나", false, false)).andExpect(status().isCreated()));
		update(admin, other, "{\"isDefault\": true}").andExpect(status().isBadRequest());
		assertThat(defaultImageIds()).containsExactly(image);

		// 켜면서 기본으로 올리면 바뀌고, 기본에서 내려온 이미지는 끌 수 있다
		update(admin, other, "{\"isDefault\": true, \"enabled\": true}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.isDefault").value(true))
				.andExpect(jsonPath("$.enabled").value(true));
		update(admin, image, "{\"enabled\": false}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.isDefault").value(false))
				.andExpect(jsonPath("$.enabled").value(false));
		assertThat(defaultImageIds()).containsExactly(other);
	}

	@Test
	@DisplayName("사용자 목록에는 켜진 이미지만 나오고, 관리자 목록에는 꺼진 이미지도 나온다")
	void userListHidesDisabled() throws Exception {
		insertUser("imgadmin3", "ADMIN", "ACTIVE", false);
		insertUser("imguser03", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("imgadmin3", PASSWORD));
		String student = accessToken(login("imguser03", PASSWORD));

		// 기본 이미지로 만든다. 이미지 표를 다른 테스트와 함께 쓰므로, 무엇이 기본인지를 다른 테스트가 남긴 것에 맡기지 않는다
		int shown = idOf(create(admin, """
				{"name": "  목록 시험 가  ", "kind": "DEV", "reference": "registry.test.example/list-a:1",
				 "libraries": "torch, torchvision", "builtAt": "2026-11-01T03:00:00Z", "isDefault": true}""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value("목록 시험 가"))
				.andExpect(jsonPath("$.enabled").value(true))
				.andExpect(jsonPath("$.builtAt").value("2026-11-01T03:00:00Z")));
		int hidden = idOf(create(admin, body("목록 시험 나", false, false)).andExpect(status().isCreated()));

		// 기본 이미지가 맨 위에 온다. 사용자에게는 레지스트리 주소를 주지 않는다
		mockMvc.perform(get(IMAGES).header(HttpHeaders.AUTHORIZATION, bearer(student)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].id").value(not(hasItem(hidden))))
				.andExpect(jsonPath("$[0].id").value(shown))
				.andExpect(jsonPath("$[0].kind").value("DEV"))
				.andExpect(jsonPath("$[0].libraries").value("torch, torchvision"))
				.andExpect(jsonPath("$[0].isDefault").value(true))
				.andExpect(jsonPath("$[0].reference").doesNotExist());
		mockMvc.perform(get(ADMIN_IMAGES).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].id").value(hasItem(shown)))
				.andExpect(jsonPath("$[*].id").value(hasItem(hidden)));
		mockMvc.perform(get(ADMIN_IMAGES).header(HttpHeaders.AUTHORIZATION, bearer(student)))
				.andExpect(status().isForbidden());

		// 끄면 사용자 목록에서 빠진다. 보내지 않은 칸은 그대로이고 null로 보낸 칸은 비워진다
		update(admin, hidden, "{\"isDefault\": true, \"enabled\": true}").andExpect(status().isOk());
		update(admin, shown, "{\"enabled\": false, \"builtAt\": null}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.libraries").value("torch, torchvision"))
				.andExpect(jsonPath("$.builtAt").value((Object) null));
		mockMvc.perform(get(IMAGES).header(HttpHeaders.AUTHORIZATION, bearer(student)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].id").value(not(hasItem(shown))))
				.andExpect(jsonPath("$[0].id").value(hidden));
	}

	private static String body(String name, boolean isDefault, boolean enabled) {
		return """
				{"name": "%s", "kind": "RUNTIME", "reference": "registry.test.example/image:1",
				 "isDefault": %s, "enabled": %s}""".formatted(name, isDefault, enabled);
	}

	private ResultActions create(String token, String body) throws Exception {
		return mockMvc.perform(post(ADMIN_IMAGES).contentType(MediaType.APPLICATION_JSON).content(body)
				.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions update(String token, int imageId, String body) throws Exception {
		return mockMvc.perform(patch(ADMIN_IMAGES + "/{id}", imageId).contentType(MediaType.APPLICATION_JSON)
				.content(body).header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private static int idOf(ResultActions created) throws Exception {
		return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
	}

	private List<Integer> defaultImageIds() {
		return jdbcTemplate.queryForList("SELECT id FROM image WHERE is_default", Integer.class);
	}
}
