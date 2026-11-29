package CAPS.CAPS_GPU_Server_Manage.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

class NoticeIntegrationTest extends IntegrationTestSupport {

	private static final String STATUS = "/api/v1/status";
	private static final String NOTICES = "/api/v1/admin/notices";

	@Test
	@DisplayName("장애는 해결 뒤에도 잠시 남고, 점검은 7일 전부터 끝날 때까지, 안내는 끝 시각까지 로그인 없이 보인다")
	void noticesAppearOnThePublicStatus() throws Exception {
		insertUser("ntcadmin", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("ntcadmin", PASSWORD));
		Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

		int incident = idOf(call(admin, post(NOTICES), """
				{"kind": "INCIDENT", "title": "ntc GPU 서버 응답 없음", "body": "연구실 네트워크를 확인하고 있습니다.",
				 "titleEn": "GPU servers not responding", "bodyEn": "We are checking the lab network."}""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.titleEn").value("GPU servers not responding"))
				.andExpect(jsonPath("$.bodyEn").value("We are checking the lab network."))
				.andExpect(jsonPath("$.stage").value("ONGOING"))
				.andExpect(jsonPath("$.visible").value(true))
				.andExpect(jsonPath("$.createdBy").value("시험 계정")));
		int soon = idOf(call(admin, post(NOTICES), """
				{"kind": "MAINTENANCE", "title": "ntc 정기 점검", "startsAt": "%s", "endsAt": "%s"}"""
				.formatted(now.plus(3, ChronoUnit.DAYS), now.plus(3, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.stage").value("SCHEDULED")));
		int far = idOf(call(admin, post(NOTICES), """
				{"kind": "MAINTENANCE", "title": "ntc 먼 점검", "startsAt": "%s", "endsAt": "%s"}"""
				.formatted(now.plus(20, ChronoUnit.DAYS), now.plus(21, ChronoUnit.DAYS)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.visible").value(false)));
		int expired = idOf(call(admin, post(NOTICES), """
				{"kind": "INFO", "title": "ntc 지난 안내", "startsAt": "%s", "endsAt": "%s"}"""
				.formatted(now.minus(2, ChronoUnit.DAYS), now.minus(1, ChronoUnit.DAYS)))
				.andExpect(status().isCreated()));

		// 로그인 없이 보이고, 진행 중인 장애가 먼저 온다
		String body = mockMvc.perform(get(STATUS)).andExpect(status().isOk())
				.andExpect(jsonPath("$.servers.total").isNumber())
				.andReturn().getResponse().getContentAsString();
		List<Integer> shown = JsonPath.read(body, "$.notices[?(@.title =~ /ntc.*/)].id");
		assertThat(shown).containsExactly(incident, soon);
		assertThat(shown).doesNotContain(far, expired);
		assertThat(JsonPath.<List<Object>>read(body, "$.notices[*].createdBy")).containsOnlyNulls();

		// 해결: '해결됨'으로 남는다. 해결 취소도 된다
		call(admin, post(NOTICES + "/" + incident + "/resolve")).andExpect(status().isOk())
				.andExpect(jsonPath("$.stage").value("RESOLVED"))
				.andExpect(jsonPath("$.resolvedAt").isNotEmpty());
		mockMvc.perform(get(STATUS)).andExpect(jsonPath("$.notices[?(@.id == " + incident + ")].stage").value("RESOLVED"));
		call(admin, post(NOTICES + "/" + incident + "/resolve").param("resolved", "false"))
				.andExpect(jsonPath("$.stage").value("ONGOING"));
		// 점검은 해결 표시 대신 끝 시각을 쓴다
		call(admin, post(NOTICES + "/" + soon + "/resolve")).andExpect(status().isBadRequest());

		// 수정과 삭제
		call(admin, patch(NOTICES + "/" + incident), """
				{"title": "ntc GPU 서버 복구 중", "body": "전원을 다시 켰습니다."}""")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.title").value("ntc GPU 서버 복구 중"))
				.andExpect(jsonPath("$.kind").value("INCIDENT"))
				// 수정할 때 영어를 보내지 않으면 영어 내용은 없어진다
				.andExpect(jsonPath("$.titleEn").doesNotExist());
		call(admin, delete(NOTICES + "/" + far)).andExpect(status().isNoContent());
		call(admin, get(NOTICES)).andExpect(jsonPath("$[?(@.id == " + far + ")]").isEmpty());
	}

	@Test
	@DisplayName("점검에는 끝 시각이 필요하고, 끝은 시작보다 뒤여야 하며, 관리자만 쓸 수 있다")
	void validatesNotices() throws Exception {
		insertUser("ntcadmin2", "ADMIN", "ACTIVE", false);
		insertUser("ntcuser2", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("ntcadmin2", PASSWORD));
		String user = accessToken(login("ntcuser2", PASSWORD));
		call(admin, post(NOTICES), "{\"kind\": \"MAINTENANCE\", \"title\": \"끝 없음\"}")
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		call(admin, post(NOTICES), "{\"kind\": \"INFO\", \"title\": \"거꾸로\", \"startsAt\": \"2026-12-02T00:00:00Z\", \"endsAt\": \"2026-12-01T00:00:00Z\"}")
				.andExpect(status().isBadRequest());
		call(admin, post(NOTICES), "{\"title\": \"종류 없음\"}").andExpect(status().isBadRequest());
		call(admin, post(NOTICES), "{\"kind\": \"INFO\", \"title\": \" \"}").andExpect(status().isBadRequest());
		call(user, post(NOTICES), "{\"kind\": \"INFO\", \"title\": \"사용자\"}").andExpect(status().isForbidden());
		call(user, get(NOTICES)).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("서비스 상태는 인스턴스를 받는 서버만 세고, 보고가 끊긴 서버의 마지막 보고 시각을 알려 준다")
	void countsServersThatOfferSeats() throws Exception {
		int before = JsonPath.read(mockMvc.perform(get(STATUS)).andReturn().getResponse().getContentAsString(), "$.servers.total");
		int beforeOnline = JsonPath.read(mockMvc.perform(get(STATUS)).andReturn().getResponse().getContentAsString(), "$.servers.online");
		insertNode("ntc-up", "ACTIVE", null, 4);
		int down = insertNode("ntc-down", "DRAINING", null, 4);
		setHeartbeatSecondsAgo(down, 3600);
		insertNode("ntc-new", "DISCOVERED", null, 4);
		mockMvc.perform(get(STATUS))
				.andExpect(jsonPath("$.servers.total").value(before + 2))
				.andExpect(jsonPath("$.servers.online").value(beforeOnline + 1))
				.andExpect(jsonPath("$.servers.offlineSince").isNotEmpty());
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
