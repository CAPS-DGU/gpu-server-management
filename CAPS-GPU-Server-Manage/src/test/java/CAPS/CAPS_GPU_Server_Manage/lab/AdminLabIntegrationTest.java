package CAPS.CAPS_GPU_Server_Manage.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 3단계(연구실, 사용자 관리) 중 연구실의 목록, 추가, 이름 수정을 실제 PostgreSQL에서 확인한다. */
class AdminLabIntegrationTest extends IntegrationTestSupport {

	private static final String LABS = "/api/v1/admin/labs";

	@Test
	@DisplayName("연구실 추가 → 목록의 구성원 수와 잔액 합 → 이름 수정. 이름이 중복되면 409를 반환한다")
	void createListRename() throws Exception {
		insertUser("labadmin", "ADMIN", "ACTIVE", false);
		insertUser("labuser00", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("labadmin", PASSWORD));

		// 이름 앞뒤의 공백은 제거하고 저장한다. 크레딧은 0이어도 소수 둘째 자리까지 출력된다
		MvcResult created = create(admin, "  가나 연구실  ")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value("가나 연구실"))
				.andExpect(jsonPath("$.memberCount").value(0))
				.andExpect(jsonPath("$.nodeCount").value(0))
				.andExpect(content().string(containsString("\"creditBalanceTotal\":0.00")))
				.andReturn();
		int labId = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		create(admin, "가나 연구실")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAB_NAME_DUPLICATED"));

		// 구성원 둘의 잔액을 더한다. 다른 연구실 구성원과 소속이 없는 사용자는 포함하지 않는다
		int otherLabId = insertLab("마바 연구실");
		insertMember("labmem01", labId, "100.50");
		insertMember("labmem02", labId, "20.25");
		insertMember("labmem03", otherLabId, "7.00");
		insertMember("labmem04", null, "3.00");
		mockMvc.perform(get(LABS).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id == " + labId + ")].memberCount").value(contains(2)))
				.andExpect(jsonPath("$[?(@.id == " + labId + ")].creditBalanceTotal").value(contains(120.75)))
				.andExpect(jsonPath("$[?(@.id == " + otherLabId + ")].memberCount").value(contains(1)));

		// 이름 수정: 다른 연구실이 사용 중인 이름은 거절하고, 현재 이름 그대로는 허용한다
		rename(admin, labId, "다라 연구실")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("다라 연구실"))
				.andExpect(jsonPath("$.memberCount").value(2));
		rename(admin, labId, "마바 연구실")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAB_NAME_DUPLICATED"));
		rename(admin, labId, "다라 연구실").andExpect(status().isOk());
		rename(admin, 999999, "없는 연구실")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		create(admin, " 　 ")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
		create(admin, "가".repeat(51)).andExpect(status().isBadRequest());
		mockMvc.perform(get(LABS).header(HttpHeaders.AUTHORIZATION, bearer(accessToken(login("labuser00", PASSWORD)))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	@DisplayName("같은 이름의 연구실 추가 요청이 동시에 들어와도 하나만 만들어진다")
	void concurrentCreateSameName() throws Exception {
		insertUser("labrace", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("labrace", PASSWORD));

		int requests = 5;
		ExecutorService pool = Executors.newFixedThreadPool(requests);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Integer>> responses = new ArrayList<>();
			for (int i = 0; i < requests; i++) {
				responses.add(pool.submit(() -> {
					start.await();
					return create(admin, "동시 연구실").andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> response : responses) {
				statuses.add(response.get());
			}
			// 중복 확인을 통과한 뒤 저장할 때 유니크 제약을 위반한 요청에도 409를 반환한다
			assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409, 409);
		} finally {
			pool.shutdownNow();
		}
	}

	private ResultActions create(String token, String name) throws Exception {
		return mockMvc.perform(json(post(LABS), Map.of("name", name)).header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions rename(String token, int labId, String name) throws Exception {
		return mockMvc.perform(json(patch(LABS + "/{id}", labId), Map.of("name", name))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	/** 소속과 잔액을 지정해 로그인하지 않는 계정을 넣는다. */
	private void insertMember(String studentNo, Integer labId, String creditBalance) {
		jdbcTemplate.update(
				"INSERT INTO users (student_no, password_hash, name, role, status, lab_id, credit_balance) "
						+ "VALUES (?, 'x', '구성원', 'RESEARCHER', 'ACTIVE', ?, ?::numeric)",
				studentNo, labId, creditBalance);
	}
}
