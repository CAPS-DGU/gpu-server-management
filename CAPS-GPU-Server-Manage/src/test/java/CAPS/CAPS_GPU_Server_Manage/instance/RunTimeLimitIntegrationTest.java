package CAPS.CAPS_GPU_Server_Manage.instance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import CAPS.CAPS_GPU_Server_Manage.instance.service.RunTimeLimitJob;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 실행 시간 상한: 카드를 나눠 쓰는 사양만, 알림 시간 전에 한 번 알리고 상한에 닿으면 중지. 카드 한 장 사양과 꺼진 설정에는 없다 */
class RunTimeLimitIntegrationTest extends IntegrationTestSupport {

	@Autowired
	private RunTimeLimitJob job;

	@AfterEach
	void reset() {
		jdbcTemplate.update("UPDATE app_setting SET value = '4' WHERE key = 'run-time-limit-hours'");
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE status = 'RUNNING'");
	}

	@Test
	@DisplayName("나눠 쓰는 사양은 3시간 40분이면 한 번 알리고, 4시간이 지나면 TIME_LIMIT으로 중지한다. 카드 한 장 사양은 그대로다")
	void limitsSharedSizes() {
		Stage s = stage("rtl");
		int warned = running(s, s.small(), 220);
		int stopped = running(s, s.small(), 241);
		int whole = running(s, s.whole(), 600);

		job.run();
		job.run();

		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'RUN_TIME_WARNING' AND instance_id = ?",
				Integer.class, warned)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForMap("SELECT status, end_reason FROM instance WHERE id = ?", stopped))
				.containsEntry("status", "STOPPING").containsEntry("end_reason", "TIME_LIMIT");
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'RUN_TIME_STOPPED' AND instance_id = ?",
				Integer.class, stopped)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, whole)).isEqualTo("RUNNING");
	}

	@Test
	@DisplayName("관리자가 상한을 0으로 바꾸면 끈다")
	void adminTurnsItOff() throws Exception {
		insertUser("rtladm", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("rtladm", PASSWORD));
		mockMvc.perform(json(put("/api/v1/admin/settings"), Map.of("runTimeLimitHours", 0, "runTimeWarningMinutes", 30))
				.header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.runTimeLimitHours").value(0));
		Stage s = stage("rtloff");
		int id = running(s, s.small(), 600);
		job.run();
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, id)).isEqualTo("RUNNING");
	}

	private record Stage(int gpu, int small, int whole, int image, String studentNo) {
	}

	private Stage stage(String key) {
		int node = insertNode(key, "ACTIVE", null, 8);
		int model = insertGpuModel("RTL card " + key, 12288, 200, 64);
		int gpu = insertGpu(node, model, 0, 12000);
		int small = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour) VALUES (?, 4096, 20, 1) RETURNING id",
				Integer.class, key + ".small");
		int whole = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour, kind) VALUES (?, 11000, 20, 3, 'WHOLE') RETURNING id",
				Integer.class, key + ".whole");
		int image = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) VALUES (?, 'RUNTIME', 'r.example/rtl:1') RETURNING id",
				Integer.class, "rtl " + key);
		insertUser(key + "u", "RESEARCHER", "ACTIVE", false);
		return new Stage(gpu, small, whole, image, key + "u");
	}

	private int running(Stage s, int tier, int minutesAgo) {
		int usable = jdbcTemplate.queryForObject("SELECT usable_mib FROM tier WHERE id = ?", Integer.class, tier);
		return jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
				+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', ?, ?, 1, 20, "
				+ "'r.example/rtl:1', now() - make_interval(mins => ?)) RETURNING id", Integer.class, userId(s.studentNo()), tier, s.image(),
				s.gpu(), "i" + minutesAgo, s.studentNo() + "-i" + minutesAgo, usable, usable + 200, minutesAgo);
	}
}
