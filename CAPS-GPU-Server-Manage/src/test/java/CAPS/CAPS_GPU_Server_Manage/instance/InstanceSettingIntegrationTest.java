package CAPS.CAPS_GPU_Server_Manage.instance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.global.security.NodeTokens;
import CAPS.CAPS_GPU_Server_Manage.instance.service.RunTimeLimitJob;
import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;

/**
 * 인스턴스 설정: 메모, 삭제 방지, 자동 중지. 접속 이름마다 하나라서 다시 시작해도 이어지고, 홈을 지우면 함께 지워진다.
 * 인스턴스는 SQL로 넣고 홈은 HomeService로 준비한다.
 */
class InstanceSettingIntegrationTest extends IntegrationTestSupport {

	@Autowired
	private RunTimeLimitJob job;

	@Autowired
	private HomeService homeService;

	@Autowired
	private UserRepository userRepository;

	@AfterEach
	void reset() {
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE status = 'RUNNING'");
	}

	@Test
	@DisplayName("메모와 삭제 방지: 상세와 목록에 보이고, 삭제 방지가 켜져 있으면 홈을 지울 수 없다. 홈을 지우면 목록에서 빠지고 설정도 지워진다")
	void memoAndDeleteProtection() throws Exception {
		Stage s = stage("isa", null);
		String user = accessToken(login(s.studentNo(), PASSWORD));
		int ended = ended(s, 30);
		String name = s.studentNo() + "-work";

		mockMvc.perform(get("/api/v1/instances/" + ended).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.settings.memo").value((Object) null))
				.andExpect(jsonPath("$.settings.deleteProtected").value(false))
				.andExpect(jsonPath("$.settings.autoStopHours").value((Object) null));
		mockMvc.perform(json(patch("/api/v1/instances/" + ended + "/settings"), Map.of("memo", "  졸업 논문 실험  ", "deleteProtected", true))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.memo").value("졸업 논문 실험"))
				.andExpect(jsonPath("$.deleteProtected").value(true));
		mockMvc.perform(json(patch("/api/v1/instances/" + ended + "/settings"), Map.of("memo", "가".repeat(201)))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(get("/api/v1/instances?scope=latest").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.content[?(@.id == " + ended + ")].memo").value(hasItem("졸업 논문 실험")));
		mockMvc.perform(get("/api/v1/users/me/homes").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$[0].deleteProtected").value(true))
				.andExpect(jsonPath("$[0].instanceId").value(ended));

		// 다른 사용자의 인스턴스는 없는 것과 같다
		insertUser("isaother", "RESEARCHER", "ACTIVE", false);
		String other = accessToken(login("isaother", PASSWORD));
		mockMvc.perform(json(patch("/api/v1/instances/" + ended + "/settings"), Map.of("memo", "x"))
				.header(HttpHeaders.AUTHORIZATION, bearer(other)))
				.andExpect(status().isNotFound());

		mockMvc.perform(delete("/api/v1/users/me/homes/" + name).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DELETE_PROTECTED"));
		// 메모를 지우고 삭제 방지를 끈다
		mockMvc.perform(json(patch("/api/v1/instances/" + ended + "/settings"), Map.of("memo", "", "deleteProtected", false))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.memo").value((Object) null));
		mockMvc.perform(delete("/api/v1/users/me/homes/" + name).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isAccepted());

		// 지우는 중인 이름: 목록에서 빠지고 설정은 없다
		mockMvc.perform(get("/api/v1/instances?scope=latest").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.content[*].id").value(not(hasItem(ended))));
		mockMvc.perform(get("/api/v1/instances?scope=all").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.content[*].id").value(hasItem(ended)));
		mockMvc.perform(get("/api/v1/instances/" + ended).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.settings").value((Object) null));
		mockMvc.perform(json(patch("/api/v1/instances/" + ended + "/settings"), Map.of("memo", "x"))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isNotFound());

		String nodeToken = connectNode("isa-machine");
		mockMvc.perform(post("/internal/runner/homes/" + name + "/deleted").header(HttpHeaders.AUTHORIZATION, bearer(nodeToken)))
				.andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM instance_setting WHERE ssh_username = ?", Integer.class, name))
				.isZero();
	}

	@Test
	@DisplayName("자동 중지: 선택지의 실행 시간 제한 이하로만 정할 수 있고, 이미 지난 시간은 받지 않는다. 시간이 지나면 AUTO_STOP으로 중지한다")
	void autoStop() throws Exception {
		Stage s = stage("isb", 4);
		String user = accessToken(login(s.studentNo(), PASSWORD));
		int running = running(s, 150);

		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("autoStopHours", 5))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isBadRequest());
		// 2시간 30분을 실행했으므로 2시간은 받지 않는다
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("autoStopHours", 2))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("autoStopHours", 3))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.autoStopHours").value(3))
				.andExpect(jsonPath("$.runTimeLimitHours").value(4));
		String stopsAt = JsonPath.read(mockMvc.perform(get("/api/v1/instances/" + running).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andReturn().getResponse().getContentAsString(), "$.stopsAt");
		String startedAt = jdbcTemplate.queryForObject("SELECT to_char(started_at + interval '3 hours', 'YYYY-MM-DD\"T\"HH24:MI') FROM instance WHERE id = ?",
				String.class, running);
		assertThat(stopsAt).startsWith(startedAt);

		// 30분 전부터 한 번 알린다
		job.run();
		job.run();
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'RUN_TIME_WARNING' AND instance_id = ?",
				Integer.class, running)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT message FROM event WHERE type = 'RUN_TIME_WARNING' AND instance_id = ?",
				String.class, running)).contains("자동 중지 설정(3시간)");

		jdbcTemplate.update("UPDATE instance SET started_at = now() - interval '181 minutes' WHERE id = ?", running);
		job.run();
		assertThat(jdbcTemplate.queryForMap("SELECT status, end_reason FROM instance WHERE id = ?", running))
				.containsEntry("status", "STOPPING").containsEntry("end_reason", "AUTO_STOP");

		// 끄면(0) 선택지의 제한만 남는다
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", running);
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("autoStopHours", 0))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.autoStopHours").value((Object) null));
	}

	@Test
	@DisplayName("접속에 쓸 SSH 키: 고른 키만 SSH 게이트웨이에 내주고, 고른 키를 지우면 선택에서도 빠진다. 모든 키로 되돌릴 수 있다")
	void sshKeysOfAnInstance() throws Exception {
		Stage s = stage("isc", null);
		String user = accessToken(login(s.studentNo(), PASSWORD));
		int uid = userId(s.studentNo());
		String name = s.studentNo() + "-work";
		int k1 = key(uid, "노트북", "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIIscKeyOneOneOneOneOneOneOneOneOneOneOneOneOne isc1", "SHA256:isc1");
		int k2 = key(uid, "연구실", "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIIscKeyTwoTwoTwoTwoTwoTwoTwoTwoTwoTwoTwoTwoTwo isc2", "SHA256:isc2");
		int running = running(s, 10);
		jdbcTemplate.update("UPDATE instance SET tunnel_port = 23411 WHERE id = ?", running);

		assertThat(routeKeys(name)).hasSize(2);
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("sshKeyIds", List.of(k1)))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sshKeyIds[0]").value(k1));
		assertThat(routeKeys(name)).hasSize(1).first().asString().endsWith("isc1");

		// 하나 이상이어야 하고, 내 키여야 한다
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("sshKeyIds", List.of()))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isBadRequest());
		insertUser("iscother", "RESEARCHER", "ACTIVE", false);
		int foreign = key(userId("iscother"), "남의 키", "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIIscKeyOtherOtherOtherOtherOtherOtherOtherOth isc3", "SHA256:isc3");
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("sshKeyIds", List.of(k1, foreign)))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isBadRequest());

		// 고른 키를 지우면 선택에서도 빠진다: 고른 키가 남지 않으면 아무 키도 통하지 않는다
		mockMvc.perform(delete("/api/v1/users/me/ssh-keys/" + k1).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().is2xxSuccessful());
		assertThat(routeKeys(name)).isEmpty();
		mockMvc.perform(get("/api/v1/instances/" + running).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.settings.sshKeyIds").isEmpty());

		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("allSshKeys", true))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sshKeyIds").value((Object) null));
		assertThat(routeKeys(name)).hasSize(1).first().asString().endsWith("isc2");
		assertThat(k2).isPositive();
	}

	@Test
	@DisplayName("JupyterLab: 실행 중에는 바꿀 수 없고, 끈 뒤에 같은 이름으로 시작한 인스턴스는 JupyterLab 없이 시작한다")
	void jupyterOff() throws Exception {
		Stage s = stage("isd", null);
		String user = accessToken(login(s.studentNo(), PASSWORD));
		setHeartbeatSecondsAgo(jdbcTemplate.queryForObject("SELECT node_id FROM gpu WHERE id = ?", Integer.class, s.gpu()), 0);
		int option = insertTestOption("isd.option", 2048, "1", s.gpu());
		int running = running(s, 10);

		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("jupyter", false))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_INSTANCE_STATE"));
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", running);
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("jupyter", false))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.jupyter").value(false));

		mockMvc.perform(json(post("/api/v1/instances"), Map.of("tierId", option, "imageId", s.image(), "name", "work"))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tools.jupyter").value(false))
				.andExpect(jsonPath("$.settings.jupyter").value(false));
		// 다른 이름의 인스턴스는 그대로 켜진다
		mockMvc.perform(json(post("/api/v1/instances"), Map.of("tierId", option, "imageId", s.image(), "name", "other"))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tools.jupyter").value(true));
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE user_id = ? AND status = 'REQUESTED'",
				userId(s.studentNo()));
	}

	private int key(int userId, String name, String publicKey, String fingerprint) {
		return jdbcTemplate.queryForObject("INSERT INTO ssh_key (user_id, name, public_key, fingerprint) VALUES (?, ?, ?, ?) RETURNING id",
				Integer.class, userId, name, publicKey, fingerprint);
	}

	/** SSH 게이트웨이가 받는 이 접속 이름의 키 목록 */
	private List<String> routeKeys(String sshUsername) throws Exception {
		String body = mockMvc.perform(get("/internal/gateway/routes").header(HttpHeaders.AUTHORIZATION, bearer(GATEWAY_TOKEN)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		List<List<String>> keys = JsonPath.read(body, "$.routes[?(@.sshUsername == '" + sshUsername + "')].authorizedKeys");
		assertThat(keys).hasSize(1);
		return keys.get(0);
	}

	@Test
	@DisplayName("시스템 변경 내용: Runner가 보고한 저장 결과가 설정과 상세에 보이고, 초기화를 요청하면 다음 인스턴스에 전달되어 실행된 뒤 꺼진다")
	void savedSystem() throws Exception {
		Stage s = stage("ise", null);
		String user = accessToken(login(s.studentNo(), PASSWORD));
		int node = jdbcTemplate.queryForObject("SELECT node_id FROM gpu WHERE id = ?", Integer.class, s.gpu());
		setHeartbeatSecondsAgo(node, 0);
		String token = "tfxn_ise_" + Long.toHexString(System.nanoTime());
		jdbcTemplate.update("UPDATE node SET token_hash = ? WHERE id = ?", NodeTokens.hash(token), node);
		int option = insertTestOption("ise.option", 2048, "1", s.gpu());

		// Runner가 시스템을 보존한다고 알린 적이 없는 이름: system이 없고 초기화를 요청할 수 없다
		int first = running(s, 10);
		mockMvc.perform(get("/api/v1/instances/" + first).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.settings.system").value((Object) null))
				.andExpect(jsonPath("$.systemStart").value((Object) null));
		mockMvc.perform(json(patch("/api/v1/instances/" + first + "/settings"), Map.of("resetSystem", true))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_INSTANCE_STATE"));

		// 끝나면서 저장했다고 보고한다. 시작할 때의 결과는 종료 보고에서 받지 않는다
		report(token, first, """
				{"status": "STOPPED", "endReason": "KILLED", "occurredAt": "%s",
				 "system": {"outcome": "SAVED", "bytes": 314572800, "archiveBytes": 104857600, "onNas": true}}"""
				.formatted(Instant.now())).andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/instances/" + first).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.systemEnd").value("SAVED"))
				.andExpect(jsonPath("$.systemStart").value((Object) null))
				.andExpect(jsonPath("$.settings.system.savedBytes").value(314572800))
				.andExpect(jsonPath("$.settings.system.savedAt").isNotEmpty())
				.andExpect(jsonPath("$.settings.system.resetRequested").value(false));

		// 초기화를 요청하면 다음에 만든 인스턴스의 sync에 실려 Runner에 전달된다
		mockMvc.perform(json(patch("/api/v1/instances/" + first + "/settings"), Map.of("resetSystem", true))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.system.resetRequested").value(true));
		String created = mockMvc.perform(json(post("/api/v1/instances"), Map.of("tierId", option, "imageId", s.image(), "name", "work"))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.settings.system.resetRequested").value(true))
				.andReturn().getResponse().getContentAsString();
		int second = JsonPath.read(created, "$.id");
		mockMvc.perform(get("/internal/runner/sync").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + second + ")].spec.home.resetSystem").value(hasItem(true)));

		// 실행되면 요청이 꺼지고 저장 기록도 지워진다(Runner가 지우고 이미지 그대로 시작했다)
		jdbcTemplate.update("UPDATE instance SET status = 'PROVISIONING', gpu_id = ? WHERE id = ?", s.gpu(), second);
		report(token, second, """
				{"status": "RUNNING", "accessInfo": {"sshHost": "127.0.0.1", "sshPort": 50001}, "occurredAt": "%s",
				 "system": {"outcome": "NONE"}}""".formatted(Instant.now())).andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/instances/" + second).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.systemStart").value("NONE"))
				.andExpect(jsonPath("$.settings.system.resetRequested").value(false))
				.andExpect(jsonPath("$.settings.system.savedBytes").value((Object) null));
		// 그다음 인스턴스에는 전달되지 않는다
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", second);
		String next = mockMvc.perform(json(post("/api/v1/instances"), Map.of("tierId", option, "imageId", s.image(), "name", "work"))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		int third = JsonPath.read(next, "$.id");
		mockMvc.perform(get("/internal/runner/sync").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + third + ")].spec.home.resetSystem").value(hasItem(false)));
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE user_id = ? AND status = 'REQUESTED'",
				userId(s.studentNo()));
	}

	private org.springframework.test.web.servlet.ResultActions report(String token, int instanceId, String body) throws Exception {
		return mockMvc.perform(post("/internal/runner/instances/{id}/status", instanceId)
				.contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body)
				.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	@Test
	@DisplayName("소프트웨어 이미지: 실행 중에는 바꿀 수 없고, 중지 후 고른 이미지는 목록과 설정에 나오며 그 이름으로 시작하면 비워진다")
	void imageChange() throws Exception {
		Stage s = stage("isi", null);
		String user = accessToken(login(s.studentNo(), PASSWORD));
		setHeartbeatSecondsAgo(jdbcTemplate.queryForObject("SELECT node_id FROM gpu WHERE id = ?", Integer.class, s.gpu()), 0);
		int option = insertTestOption("isi.option", 2048, "1", s.gpu());
		int other = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES ('is isi other', 'RUNTIME', 'r.example/is:2') RETURNING id",
				Integer.class);
		int disabled = jdbcTemplate.queryForObject(
				"INSERT INTO image (name, kind, reference, enabled) VALUES ('is isi off', 'RUNTIME', 'r.example/is:3', FALSE) RETURNING id", Integer.class);
		int running = running(s, 10);

		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("imageId", other))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_INSTANCE_STATE"));
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", running);
		// 제공하지 않는 이미지는 고를 수 없다
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("imageId", disabled))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("imageId", other))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.imageId").value(other));
		mockMvc.perform(get("/api/v1/instances?scope=latest").header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[?(@.id == " + running + ")].nextImageId").value(hasItem(other)));
		// 마지막으로 실행한 이미지를 고르면 선택이 없어진다
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("imageId", s.image()))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.imageId").doesNotExist());
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("imageId", other))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk());

		// 그 이름으로 시작하면 고른 이미지는 비워지고, 그 인스턴스의 이미지가 기준이 된다
		mockMvc.perform(json(post("/api/v1/instances"), Map.of("tierId", option, "imageId", other, "name", "work"))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.settings.imageId").doesNotExist());
		assertThat(jdbcTemplate.queryForObject("SELECT image_id FROM instance_setting WHERE ssh_username = ?", Long.class,
				s.studentNo() + "-work")).isNull();
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE user_id = ? AND status = 'REQUESTED'",
				userId(s.studentNo()));
	}

	@Test
	@DisplayName("환경 변수: 실행 중에는 바꿀 수 없고, 쓸 수 없는 이름과 값은 400이며, 저장한 것은 그 이름으로 시작한 인스턴스의 sync에 실린다")
	void env() throws Exception {
		Stage s = stage("isv", null);
		String user = accessToken(login(s.studentNo(), PASSWORD));
		int nodeId = jdbcTemplate.queryForObject("SELECT node_id FROM gpu WHERE id = ?", Integer.class, s.gpu());
		setHeartbeatSecondsAgo(nodeId, 0);
		String token = "tfxn_isv_" + Long.toHexString(System.nanoTime());
		jdbcTemplate.update("UPDATE node SET token_hash = ? WHERE id = ?", NodeTokens.hash(token), nodeId);
		int option = insertTestOption("isv.option", 2048, "1", s.gpu());
		int running = running(s, 10);
		Map<String, Object> wandb = Map.of("name", "WANDB_PROJECT", "value", "thesis run 1");

		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("env", List.of(wandb)))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_INSTANCE_STATE"));
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", running);
		for (Map<String, Object> bad : List.of(Map.<String, Object>of("name", "1BAD", "value", "x"),
				Map.<String, Object>of("name", "LD_PRELOAD", "value", "/tmp/x.so"),
				Map.<String, Object>of("name", "CUDA_DEVICE_MEMORY_LIMIT", "value", "0"),
				Map.<String, Object>of("name", "PATH", "value", "/tmp"),
				Map.<String, Object>of("name", "QUOTED", "value", "a\"b"),
				Map.<String, Object>of("name", "LINES", "value", "a\nb"))) {
			mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("env", List.of(bad)))
					.header(HttpHeaders.AUTHORIZATION, bearer(user)))
					.andExpect(status().isBadRequest());
		}
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"), Map.of("env", List.of(wandb, wandb)))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isBadRequest());
		mockMvc.perform(json(patch("/api/v1/instances/" + running + "/settings"),
				Map.of("env", List.of(wandb, Map.of("name", "HF_HOME", "value", "/home/user/.cache/hf"))))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.env.length()").value(2))
				.andExpect(jsonPath("$.env[0].name").value("HF_HOME"))
				.andExpect(jsonPath("$.env[1].value").value("thesis run 1"));

		// 그 이름으로 시작한 인스턴스의 sync에 실린다. JupyterLab 토큰은 그대로 함께 있다
		String created = mockMvc.perform(json(post("/api/v1/instances"), Map.of("tierId", option, "imageId", s.image(), "name", "work"))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		int next = JsonPath.read(created, "$.id");
		mockMvc.perform(get("/internal/runner/sync").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + next + ")].spec.env.WANDB_PROJECT").value(hasItem("thesis run 1")))
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + next + ")].spec.env.HF_HOME").value(hasItem("/home/user/.cache/hf")))
				.andExpect(jsonPath("$.instances[?(@.instanceId == " + next + ")].spec.env.JUPYTER_TOKEN").exists());
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE user_id = ? AND status IN ('REQUESTED', 'PROVISIONING')",
				userId(s.studentNo()));
		// 빈 배열을 보내면 모두 지운다
		mockMvc.perform(json(patch("/api/v1/instances/" + next + "/settings"), Map.of("env", List.of()))
				.header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.env.length()").value(0));
	}

	private record Stage(int gpu, int tier, int image, String studentNo) {
	}

	private Stage stage(String key, Integer limitHours) {
		int node = insertNode(key, "ACTIVE", null, 8);
		int model = insertGpuModel("IS card " + key, 12288, 200, 64);
		int gpu = insertGpu(node, model, 0, 12000);
		int tier = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour, run_time_limit_hours) VALUES (?, 4096, 20, 1, ?) RETURNING id",
				Integer.class, key + ".small", limitHours);
		int image = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES (?, 'RUNTIME', 'r.example/is:1') RETURNING id",
				Integer.class, "is " + key);
		insertUser(key + "u", "RESEARCHER", "ACTIVE", false);
		homeService.prepareFor(userRepository.findById((long) userId(key + "u")).orElseThrow(), key + "u-work", 20);
		return new Stage(gpu, tier, image, key + "u");
	}

	private int running(Stage s, int minutesAgo) {
		return jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
				+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) VALUES (?, ?, ?, ?, 'work', ?, 'RUNNING', 4096, 4296, 1, 20, "
				+ "'r.example/is:1', now() - make_interval(mins => ?)) RETURNING id", Integer.class, userId(s.studentNo()), s.tier(), s.image(),
				s.gpu(), s.studentNo() + "-work", minutesAgo);
	}

	private int ended(Stage s, int minutesAgo) {
		return jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, end_reason, usable_mib, "
				+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at, ended_at) VALUES (?, ?, ?, ?, 'work', ?, 'STOPPED', 'USER_STOP', 4096, 4296, 1, 20, "
				+ "'r.example/is:1', now() - make_interval(mins => ?), now()) RETURNING id", Integer.class, userId(s.studentNo()), s.tier(), s.image(),
				s.gpu(), s.studentNo() + "-work", minutesAgo);
	}

	private String connectNode(String machineId) throws Exception {
		String body = mockMvc.perform(json(post("/internal/runner/nodes/connect"), Map.of("machineId", machineId,
				"hostname", machineId, "address", "192.168.0.31", "gpus", List.of()))
				.header(HttpHeaders.AUTHORIZATION, bearer(RUNNER_TOKEN)))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.nodeToken");
	}
}
