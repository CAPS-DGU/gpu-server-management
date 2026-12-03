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
 * 이미지의 기본 지정과 목록을 실제 PostgreSQL에서 확인한다.
 * 이미지 테이블은 여러 테스트가 함께 사용하므로, 테스트마다 자기가 만든 이미지의 id로만 확인한다.
 */
class ImageIntegrationTest extends IntegrationTestSupport {

	private static final String ADMIN_IMAGES = "/api/v1/admin/images";
	private static final String IMAGES = "/api/v1/images";

	@Test
	@DisplayName("기본 이미지를 바꾸면 이전 기본 지정은 해제되고, 여러 요청이 동시에 바꿔도 기본 이미지는 하나다")
	void defaultStaysSingle() throws Exception {
		insertUser("imgadmin1", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("imgadmin1", PASSWORD));

		// 기본으로 만들면 이전 기본 지정이 해제된다
		int first = idOf(create(admin, body("기본 시험 가", true, true))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.isDefault").value(true))
				.andExpect(jsonPath("$.default").doesNotExist())
				.andExpect(jsonPath("$.activeInstances").value(0)));
		int second = idOf(create(admin, body("기본 시험 나", true, true)).andExpect(status().isCreated()));
		assertThat(defaultImageIds()).containsExactly(second);

		// 수정해서 기본으로 지정해도 마찬가지다. 관리자용 목록에서는 기본 이미지가 맨 앞에 나온다
		update(admin, first, "{\"isDefault\": true}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.isDefault").value(true));
		assertThat(defaultImageIds()).containsExactly(first);
		mockMvc.perform(get(ADMIN_IMAGES).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value(first))
				.andExpect(jsonPath("$[?(@.isDefault == true)].id").value(contains(first)));

		// 서로 다른 이미지를 동시에 기본으로 지정한다. 순서대로 처리되어 모두 성공하고 기본 이미지는 하나만 남는다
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
	@DisplayName("기본 이미지는 비활성화하거나 기본 지정을 해제할 수 없고, 다른 이미지를 기본으로 지정한 뒤에는 비활성화할 수 있다")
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
		// 거절된 요청은 다른 필드도 바꾸지 않는다
		update(admin, image, "{\"name\": \"바뀌면 안 되는 이름\", \"enabled\": false}").andExpect(status().isBadRequest());
		assertThat(jdbcTemplate.queryForMap("SELECT name, is_default, enabled FROM image WHERE id = ?", image))
				.containsEntry("name", "끄기 시험 가")
				.containsEntry("is_default", true)
				.containsEntry("enabled", true);

		// 비활성화된 상태로는 기본 이미지가 될 수 없다
		create(admin, body("끄기 시험 나", true, false))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		int other = idOf(create(admin, body("끄기 시험 나", false, false)).andExpect(status().isCreated()));
		update(admin, other, "{\"isDefault\": true}").andExpect(status().isBadRequest());
		assertThat(defaultImageIds()).containsExactly(image);

		// 활성화하면서 기본으로 지정하면 기본 이미지가 바뀌고, 기본 지정이 해제된 이미지는 비활성화할 수 있다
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
	@DisplayName("사용자용 목록에는 활성화된 이미지만 포함되고, 관리자용 목록에는 비활성화된 이미지도 포함된다")
	void userListHidesDisabled() throws Exception {
		insertUser("imgadmin3", "ADMIN", "ACTIVE", false);
		insertUser("imguser03", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("imgadmin3", PASSWORD));
		String student = accessToken(login("imguser03", PASSWORD));

		// 기본 이미지로 만든다. 이미지 테이블을 다른 테스트와 함께 사용하므로, 어떤 이미지가 기본인지를 다른 테스트가 남긴 데이터에 맡기지 않는다
		int shown = idOf(create(admin, """
				{"name": "  목록 시험 가  ", "kind": "DEV", "reference": "registry.test.example/list-a:1",
				 "libraries": "torch, torchvision", "builtAt": "2026-11-01T03:00:00Z", "isDefault": true}""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value("목록 시험 가"))
				.andExpect(jsonPath("$.enabled").value(true))
				.andExpect(jsonPath("$.builtAt").value("2026-11-01T03:00:00Z")));
		int hidden = idOf(create(admin, body("목록 시험 나", false, false)).andExpect(status().isCreated()));

		// 기본 이미지가 맨 앞에 나온다. 사용자에게는 레지스트리 주소를 반환하지 않는다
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

		// 비활성화하면 사용자용 목록에서 빠진다. 보내지 않은 필드는 그대로이고 null로 보낸 필드는 비워진다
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

	@Test
	@DisplayName("이미지는 배포판과 기본 패키지 여부를 가지며, 패키지가 없는 이미지는 다른 이미지의 보정 결과를 쓴다")
	void distributionPackagesAndCalibrationImage() throws Exception {
		insertUser("imgadmin4", "ADMIN", "ACTIVE", false);
		insertUser("imguser04", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("imgadmin4", PASSWORD));
		String student = accessToken(login("imguser04", PASSWORD));

		// 배포판을 적지 않으면 Ubuntu 24.04, 기본 패키지 포함이다
		int full = idOf(create(admin, body("배포판 시험 가", false, true))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.osFamily").value("UBUNTU"))
				.andExpect(jsonPath("$.osName").value("Ubuntu 24.04"))
				.andExpect(jsonPath("$.packages").value(true))
				.andExpect(jsonPath("$.calibrationImageId").value((Object) null)));
		int base = idOf(create(admin, """
				{"name": "배포판 시험 나", "kind": "RUNTIME", "reference": "registry.test.example/debian-base:1",
				 "osFamily": "DEBIAN", "osName": "Debian 12", "packages": false, "calibrationImageId": %d}""".formatted(full))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.osFamily").value("DEBIAN"))
				.andExpect(jsonPath("$.packages").value(false))
				.andExpect(jsonPath("$.calibrationImageId").value(full)));

		// 사용자용 목록에도 배포판과 패키지 여부가 나온다
		mockMvc.perform(get(IMAGES).header(HttpHeaders.AUTHORIZATION, bearer(student)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id == %d)].osName".formatted(base)).value(contains("Debian 12")))
				.andExpect(jsonPath("$[?(@.id == %d)].packages".formatted(base)).value(contains(false)));

		// 보정 이미지는 자기 자신, 패키지가 없는 이미지, 다른 이미지의 보정 결과를 쓰는 이미지일 수 없다
		update(admin, full, "{\"calibrationImageId\": %d}".formatted(full)).andExpect(status().isBadRequest());
		create(admin, """
				{"name": "배포판 시험 다", "kind": "RUNTIME", "reference": "registry.test.example/rhel-base:1",
				 "osFamily": "RHEL", "osName": "Red Hat UBI 9", "packages": false, "calibrationImageId": %d}""".formatted(base))
				.andExpect(status().isBadRequest());
		create(admin, """
				{"name": "배포판 시험 라", "kind": "RUNTIME", "reference": "registry.test.example/x:1", "osFamily": "ubuntu"}""")
				.andExpect(status().isBadRequest());

		// 0을 보내면 자기 보정 결과를 쓰게 되돌린다. 배포판 값도 고칠 수 있다
		update(admin, base, "{\"calibrationImageId\": 0, \"osName\": \"Debian 12 (bookworm)\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.calibrationImageId").value((Object) null))
				.andExpect(jsonPath("$.osName").value("Debian 12 (bookworm)"))
				.andExpect(jsonPath("$.packages").value(false));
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
