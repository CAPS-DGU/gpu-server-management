package CAPS.CAPS_GPU_Server_Manage.outage;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 상태 페이지의 90일 기록: 로그인 없이 웹사이트와 GPU 서버 전체, 로그인하면 서버별 기록도. 백엔드 재시작 끊김은 서버 기록에서 뺀다 */
class StatusHistoryIntegrationTest extends IntegrationTestSupport {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	@Test
	@DisplayName("어제 2시간 끊긴 서버는 어제가 MAJOR로 보이고, 서버 이름은 로그인한 사용자에게만 보인다")
	void historyPublicAndSignedIn() throws Exception {
		int nodeId = insertNode("hist-a", "ACTIVE", null, 4);
		LocalDate yesterday = LocalDate.now(SEOUL).minusDays(1);
		Instant noon = yesterday.atTime(12, 0).atZone(SEOUL).toInstant();
		jdbcTemplate.update("UPDATE node SET registered_at = ? WHERE id = ?", Timestamp.from(noon.minusSeconds(86400 * 3)), nodeId);
		jdbcTemplate.update("INSERT INTO node_outage (node_id, started_at, detected_at, ended_at, cause) VALUES (?, ?, ?, ?, 'NETWORK')",
				nodeId, Timestamp.from(noon), Timestamp.from(noon.plusSeconds(40)), Timestamp.from(noon.plusSeconds(7200)));
		// 백엔드 재시작 때문인 끊김은 서버 기록에 넣지 않는다
		jdbcTemplate.update("INSERT INTO node_outage (node_id, started_at, detected_at, ended_at, cause) VALUES (?, ?, ?, ?, 'BACKEND_RESTART')",
				nodeId, Timestamp.from(noon.minusSeconds(86400)), Timestamp.from(noon.minusSeconds(86390)), Timestamp.from(noon.minusSeconds(86340)));

		String day = "$.servers[?(@.name == 'hist-a')].days[?(@.date == '%s')].level";
		mockMvc.perform(get("/api/v1/status/history"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.components", hasSize(2)))
				.andExpect(jsonPath("$.components[0].key").value("website"))
				.andExpect(jsonPath("$.components[1].key").value("gpu"))
				.andExpect(jsonPath("$.components[1].days", hasSize(90)))
				.andExpect(jsonPath("$.servers").doesNotExist());

		insertUser("histuser", "STUDENT", "ACTIVE", false);
		String token = accessToken(login("histuser", PASSWORD));
		mockMvc.perform(get("/api/v1/status/history").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath(day.formatted(yesterday)).value(org.hamcrest.Matchers.contains("MAJOR")))
				.andExpect(jsonPath(day.formatted(yesterday.minusDays(1))).value(org.hamcrest.Matchers.contains("OK")))
				// 등록 전 날은 기록 없음
				.andExpect(jsonPath(day.formatted(yesterday.minusDays(10))).value(org.hamcrest.Matchers.contains("NONE")));
	}
}
