package CAPS.CAPS_GPU_Server_Manage.roster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 가입 명단: 명단에 있는 학번(과 이름)으로 가입하면 바로 승인되고, 아니면 관리자를 기다린다.
 * 명단 항목은 한 번만 쓰고, 기한이 지난 명단은 쓰지 않으며, 대기 중인 계정은 명단을 올린 뒤 한 번에 승인할 수 있다.
 */
class RosterIntegrationTest extends IntegrationTestSupport {

	private static final String ROSTERS = "/api/v1/admin/rosters";
	private static final AtomicInteger IP = new AtomicInteger(10);
	private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Seoul"));

	@Test
	@DisplayName("명단에 있으면 바로 승인되고 시작 크레딧을 받으며, 이름이 다르거나 기한이 지나면 기다리고, 늦게 올린 명단으로 대기 계정을 승인한다")
	void rosterApprovals() throws Exception {
		insertUser("rosadmin", "ADMIN", "ACTIVE", false);
		insertUser("rosstud", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("rosadmin", PASSWORD));
		String student = accessToken(login("rosstud", PASSWORD));

		// 관리자만, 학번 형식이 아닌 행은 거절
		createRoster(student, "남의 명단", null, List.of(row("ros00001", null))).andExpect(status().isForbidden());
		createRoster(admin, "잘못된 명단", null, List.of(row("ab", null), row("ros00001", null)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		// 대문자는 소문자로, 같은 학번은 처음 것만
		String created = createRoster(admin, "딥러닝 2027-1", TODAY.plusDays(30),
				List.of(row("ROS00001", "홍 길동"), row("ros00002", null), row("ros00001", "중복")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.entries").value(2))
				.andExpect(jsonPath("$.active").value(true))
				.andExpect(jsonPath("$.createdBy").isNotEmpty())
				.andReturn().getResponse().getContentAsString();
		int course = JsonPath.read(created, "$.id");

		// 이름은 공백을 무시하고 맞춘다 → 바로 승인, 시작 크레딧
		signup("ros00001", "홍길동").andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.approvedVia").value("딥러닝 2027-1"));
		String approved = accessToken(login("ros00001", PASSWORD));
		mockMvc.perform(get("/api/v1/users/me/credits").header(HttpHeaders.AUTHORIZATION, bearer(approved)))
				.andExpect(jsonPath("$.balance").value(15.0));
		// 이름이 없는 항목은 학번만 본다
		signup("ros00002", "아무 이름").andExpect(jsonPath("$.status").value("ACTIVE"));
		// 명단에 없으면 기다린다
		signup("ros00003", "명단 밖").andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.approvedVia").doesNotExist());

		// 이름이 다르면 기다리고, 관리자 목록에 이유가 나온다
		createRoster(admin, "연구실 A", null, List.of(row("ros00004", "김철수"))).andExpect(status().isCreated());
		signup("ros00004", "이영희").andExpect(jsonPath("$.status").value("PENDING"));
		// 기한이 지난 명단은 쓰지 않는다
		createRoster(admin, "지난 학기", TODAY.minusDays(1), List.of(row("ros00006", "최지난"))).andExpect(status().isCreated());
		signup("ros00006", "최지난").andExpect(jsonPath("$.status").value("PENDING"));
		mockMvc.perform(get("/api/v1/admin/users").param("status", "PENDING").param("q", "ros0000")
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[?(@.studentNo == 'ros00004')].rosterHint.status").value(contains("NAME_MISMATCH")))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'ros00006')].rosterHint.status").value(contains("EXPIRED")))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'ros00003')].rosterHint").value(contains((Object) null)));

		// 먼저 가입해 기다리던 사람: 명단을 올리면 waiting에 세고, 한 번에 승인한다
		signup("ros00005", "박지민").andExpect(jsonPath("$.status").value("PENDING"));
		String late = createRoster(admin, "신입생 2027", null, List.of(row("ros00005", "박지민"), row("ros00007", null)))
				.andExpect(jsonPath("$.waiting").value(1))
				.andReturn().getResponse().getContentAsString();
		int lateId = JsonPath.read(late, "$.id");
		mockMvc.perform(post(ROSTERS + "/" + lateId + "/approve-waiting").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.approved").value(1));
		mockMvc.perform(get("/api/v1/admin/users").param("q", "ros00005").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
				.andExpect(jsonPath("$.content[0].approval.via").value("신입생 2027"));

		// 명단 목록과 항목: 쓴 항목에는 계정이 나온다
		mockMvc.perform(get(ROSTERS).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$[?(@.id == " + course + ")].used").value(contains(2)));
		mockMvc.perform(get(ROSTERS + "/" + course + "/entries").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'ros00001')].usedBy.name").value(contains("홍길동")));

		// 관리자가 직접 승인하면 누가 승인했는지 남는다
		int waitingId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE student_no = 'ros00003'", Integer.class);
		mockMvc.perform(json(post("/api/v1/admin/users/" + waitingId + "/approve"), Map.of("role", "STUDENT"))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.approval.by").isNotEmpty())
				.andExpect(jsonPath("$.approval.via").doesNotExist());
		// 동의한 안내의 판이 남는다
		assertThat(jdbcTemplate.queryForObject("SELECT consent_version FROM users WHERE student_no = 'ros00003'", String.class))
				.isNotBlank();

		// 명단을 지워도 승인된 계정과 승인 경로는 남는다
		mockMvc.perform(delete(ROSTERS + "/" + course).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForObject("SELECT approved_via FROM users WHERE student_no = 'ros00001'", String.class))
				.isEqualTo("딥러닝 2027-1");
	}

	@Test
	@DisplayName("반 보기: 가입한 사람의 활성 인스턴스, 사용 시간, 쓴 크레딧과 CSV(BOM, 수식 방지)")
	void classView() throws Exception {
		insertUser("rosview", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("rosview", PASSWORD));
		insertUser("rosv0003", "STUDENT", "ACTIVE", false);
		String created = createRoster(admin, "반 보기 시험", null,
				List.of(row("rosv0001", "가입함"), row("rosv0002", "=SUM(1)"), row("rosv0003", "이미 있음")))
				.andReturn().getResponse().getContentAsString();
		int rosterId = JsonPath.read(created, "$.id");
		signup("rosv0001", "가입함").andExpect(jsonPath("$.status").value("ACTIVE"));
		int userId = userId("rosv0001");
		int tierId = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb) VALUES ('rosv.small', 1024, 10) RETURNING id", Integer.class);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES ('rosv', 'RUNTIME', 'registry.test.example/rosv:1') RETURNING id", Integer.class);
		Integer instanceId = jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, usable_mib, "
				+ "credit_per_hour, disk_quota_gb, image_reference, started_at, ended_at) VALUES (?, ?, ?, 'rosv0001', 'STOPPED', 1024, 1, 10, "
				+ "'registry.test.example/rosv:1', now(), now() + interval '60 minutes') RETURNING id",
				Integer.class, userId, tierId, imageId);
		jdbcTemplate.update("INSERT INTO credit_transaction (user_id, type, amount, balance_after, instance_id) VALUES (?, 'USAGE', -1.00, 14.00, ?)",
				userId, instanceId);

		mockMvc.perform(get(ROSTERS + "/" + rosterId + "/entries").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0001')].usage.hours").value(contains(1.0)))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0001')].usage.credits").value(contains(1.0)))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0001')].usage.activeInstances").value(contains(0)))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0001')].account").value(contains("VIA_ROSTER")))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0003')].account").value(contains("EXISTING")))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0003')].usage.hours").value(contains(0.0)))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0002')].account").value(contains("NONE")))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'rosv0002')].usage").value(contains((Object) null)));
		String csv = mockMvc.perform(get(ROSTERS + "/" + rosterId + "/export.csv").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
		assertThat(csv).startsWith("\uFEFFstudent_id,name_on_roster,account,account_name,active_instances,hours_used,credits_used\r\n")
				.contains("rosv0001,가입함,via roster,가입함,0,1.00,1.00\r\n")
				.contains("rosv0003,이미 있음,existing,시험 계정,0,0.00,0.00\r\n")
				.contains("rosv0002,'=SUM(1),none,,,,\r\n");
	}

	@Test
	@DisplayName("개인정보 수집·이용에 동의하지 않으면 가입할 수 없다")
	void consentRequired() throws Exception {
		Map<String, Object> body = new HashMap<>(Map.of("studentNo", "rosnocon", "name", "동의 안 함", "password", PASSWORD));
		mockMvc.perform(json(post("/api/v1/auth/signup"), body).with(fromIp())).andExpect(status().isBadRequest());
		body.put("consent", false);
		mockMvc.perform(json(post("/api/v1/auth/signup"), body).with(fromIp())).andExpect(status().isBadRequest());
	}

	private ResultActions createRoster(String token, String name, LocalDate validUntil, List<Map<String, Object>> entries)
			throws Exception {
		Map<String, Object> body = new HashMap<>();
		body.put("name", name);
		body.put("role", "STUDENT");
		body.put("startingCredits", 15);
		body.put("validUntil", validUntil == null ? null : validUntil.toString());
		body.put("entries", entries);
		return mockMvc.perform(json(post(ROSTERS), body).header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private static Map<String, Object> row(String studentNo, String name) {
		Map<String, Object> row = new HashMap<>();
		row.put("studentNo", studentNo);
		row.put("name", name);
		return row;
	}

	private ResultActions signup(String studentNo, String name) throws Exception {
		return mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", studentNo, "name", name, "password", PASSWORD, "consent", true)).with(fromIp()));
	}

	/** 가입 신청은 IP마다 횟수 제한이 있어 요청마다 다른 주소를 쓴다 */
	private static org.springframework.test.web.servlet.request.RequestPostProcessor fromIp() {
		String ip = "198.51.100." + IP.incrementAndGet();
		return request -> {
			request.setRemoteAddr(ip);
			return request;
		};
	}
}
