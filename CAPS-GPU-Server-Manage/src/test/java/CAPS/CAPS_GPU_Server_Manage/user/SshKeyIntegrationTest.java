package CAPS.CAPS_GPU_Server_Manage.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.service.SshKeyExpiryJob;

/** 내 SSH 키의 목록, 등록, 삭제를 실제 PostgreSQL에서 확인한다. */
class SshKeyIntegrationTest extends IntegrationTestSupport {

	private static final String KEYS = "/api/v1/users/me/ssh-keys";
	private static final String POLICY = "/api/v1/admin/settings/ssh-keys";

	@Autowired
	private SshKeyExpiryJob job;

	/** ssh-keygen으로 만든 테스트용 키와, ssh-keygen -lf 가 출력한 키의 지문 */
	private static final String PUBLIC_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJRM3Xd0OJ4BZsSlsX6R2YYs3uSjaxgbUqtQhlKi4B4z";
	private static final String FINGERPRINT = "SHA256:/TP9f+Ml1KCPfjSlO3zIgrZTbeNJwI4nJRzOH69p7S8";

	@Test
	@DisplayName("공개 키가 아닌 입력은 거절 → 키 등록 → 목록과 내 정보에 반영 → 같은 키는 거절 → 삭제")
	void registerListDelete() throws Exception {
		insertUser("keyowner", "STUDENT", "ACTIVE", false);
		String token = accessToken(login("keyowner", PASSWORD));

		// 공개 키가 아닌 입력에는 400 SSH_KEY_INVALID를 반환하고 저장하지 않는다. 개별 형식 검사는 SshPublicKeyTest에서 확인한다
		register(token, "노트북", "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXk=\n-----END OPENSSH PRIVATE KEY-----")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("SSH_KEY_INVALID"));
		// 줄바꿈 없는 공백(U+00A0)만 있는 이름은 빈 이름과 같다
		register(token, "\u00A0", "ssh-ed25519 AAAA")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));

		// 등록: 종류와 지문을 계산해 반환한다. 공개 키 본문은 응답에 넣지 않는다
		MvcResult added = register(token, " 노트북 ", PUBLIC_KEY + " me@laptop\n")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value("노트북"))
				.andExpect(jsonPath("$.keyType").value("ssh-ed25519"))
				.andExpect(jsonPath("$.fingerprint").value(FINGERPRINT))
				.andExpect(jsonPath("$.createdAt", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$")))
				.andExpect(jsonPath("$.publicKey").doesNotExist())
				.andReturn();
		int keyId = JsonPath.read(added.getResponse().getContentAsString(), "$.id");

		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].id").value(keyId))
				.andExpect(jsonPath("$[0].fingerprint").value(FINGERPRINT));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(jsonPath("$.sshKeyCount").value(1));

		// 같은 키는 이름과 설명을 바꿔도 다시 등록되지 않는다
		register(token, "데스크톱", PUBLIC_KEY + " other@desktop")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SSH_KEY_DUPLICATED"));

		// 삭제하면 목록에서 빠지고, 이미 삭제한 키는 없는 키와 똑같이 404를 반환한다
		mockMvc.perform(delete(KEYS + "/{id}", keyId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isNoContent());
		mockMvc.perform(delete(KEYS + "/{id}", keyId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(jsonPath("$.sshKeyCount").value(0));
	}

	@Test
	@DisplayName("키는 10개까지 등록되고, 다른 사용자의 키는 목록에 보이지 않으며 삭제할 수도 없다")
	void limitAndOwnership() throws Exception {
		insertUser("keyfull", "STUDENT", "ACTIVE", false);
		insertUser("keyother", "STUDENT", "ACTIVE", false);
		String owner = accessToken(login("keyfull", PASSWORD));
		String other = accessToken(login("keyother", PASSWORD));

		MvcResult first = register(owner, "키 1", newEd25519Key()).andExpect(status().isCreated()).andReturn();
		int firstId = JsonPath.read(first.getResponse().getContentAsString(), "$.id");
		for (int i = 2; i <= 10; i++) {
			register(owner, "키 " + i, newEd25519Key()).andExpect(status().isCreated());
		}
		register(owner, "키 11", newEd25519Key())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("SSH_KEY_LIMIT_EXCEEDED"));

		// 다른 사용자에게는 보이지 않고, 삭제하려 하면 없는 키와 똑같이 404를 반환한다
		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(other)))
				.andExpect(jsonPath("$.length()").value(0));
		mockMvc.perform(delete(KEYS + "/{id}", firstId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
				.andExpect(jsonPath("$.length()").value(10))
				.andExpect(jsonPath("$[0].id").value(firstId));

		// 하나를 삭제하면 그만큼 다시 등록할 수 있다
		mockMvc.perform(delete(KEYS + "/{id}", firstId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
				.andExpect(status().isNoContent());
		register(owner, "키 11", newEd25519Key()).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("사용 기간: 등록하면 60일 → 지웠다 다시 등록해도 기간은 그대로 → 끝난 키는 세지 않고 다시 등록할 수 없음 → 예고와 만료 알림은 한 번씩 → 관리자가 기간을 바꿈")
	void expiry() throws Exception {
		insertUser("keyexp", "STUDENT", "ACTIVE", false);
		insertUser("keyexpadmin", "ADMIN", "ACTIVE", false);
		int userId = userId("keyexp");
		String token = accessToken(login("keyexp", PASSWORD));
		String admin = accessToken(login("keyexpadmin", PASSWORD));
		try {
			mockMvc.perform(get(KEYS + "/policy").header(HttpHeaders.AUTHORIZATION, bearer(token)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.lifetimeDays").value(60));

			// 등록하면 60일 뒤에 끝난다
			String key = newEd25519Key();
			MvcResult added = register(token, "노트북", key).andExpect(status().isCreated())
					.andExpect(jsonPath("$.expiresAt", matchesPattern("^\\d{4}-\\d{2}-\\d{2}T.*Z$"))).andReturn();
			int keyId = JsonPath.read(added.getResponse().getContentAsString(), "$.id");
			assertThat(daysLeft(keyId)).isBetween(59.9, 60.1);

			// 기간이 남은 키를 지웠다 다시 등록하면 원래의 만료 시각을 이어받는다
			jdbcTemplate.update("UPDATE ssh_key SET expires_at = now() + INTERVAL '3 days' WHERE id = ?", keyId);
			mockMvc.perform(delete(KEYS + "/{id}", keyId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
					.andExpect(status().isNoContent());
			added = register(token, "노트북 다시", key).andExpect(status().isCreated()).andReturn();
			keyId = JsonPath.read(added.getResponse().getContentAsString(), "$.id");
			assertThat(daysLeft(keyId)).isBetween(2.9, 3.1);

			// 7일 안에 끝나는 키는 한 번만 예고한다
			job.run();
			job.run();
			assertThat(events(userId, "SSH_KEY_EXPIRING")).isEqualTo(1);
			assertThat(events(userId, "SSH_KEY_EXPIRED")).isZero();

			// 기간이 끝나면: 쓸 수 있는 키로 세지 않고, 한 번 알리고, 같은 키는 다시 등록할 수 없다(지운 뒤에도)
			jdbcTemplate.update("UPDATE ssh_key SET expires_at = now() - INTERVAL '1 minute' WHERE id = ?", keyId);
			mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
					.andExpect(jsonPath("$.sshKeyCount").value(0));
			job.run();
			job.run();
			assertThat(events(userId, "SSH_KEY_EXPIRED")).isEqualTo(1);
			assertThat(jdbcTemplate.queryForObject(
					"SELECT message FROM event WHERE user_id = ? AND type = 'SSH_KEY_EXPIRED'", String.class, userId))
					.contains("쓸 수 있는 키가 없으므로").doesNotContain("노트북");
			register(token, "같은 키", key).andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("SSH_KEY_EXPIRED"));
			mockMvc.perform(delete(KEYS + "/{id}", keyId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
					.andExpect(status().isNoContent());
			register(token, "같은 키", key).andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("SSH_KEY_EXPIRED"));

			// 기간은 관리자만 바꾼다. 줄이면 이미 등록된 키도 새 기간에 맞추고, 늘려도 등록된 키는 늘어나지 않는다
			MvcResult other = register(token, "데스크톱", newEd25519Key()).andExpect(status().isCreated()).andReturn();
			int otherId = JsonPath.read(other.getResponse().getContentAsString(), "$.id");
			mockMvc.perform(json(put(POLICY), Map.of("lifetimeDays", 30)).header(HttpHeaders.AUTHORIZATION, bearer(token)))
					.andExpect(status().isForbidden());
			mockMvc.perform(json(put(POLICY), Map.of("lifetimeDays", 366)).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
					.andExpect(status().isBadRequest());
			mockMvc.perform(json(put(POLICY), Map.of("lifetimeDays", 30)).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
					.andExpect(status().isOk()).andExpect(jsonPath("$.lifetimeDays").value(30));
			assertThat(daysLeft(otherId)).isBetween(29.9, 30.1);
			mockMvc.perform(json(put(POLICY), Map.of("lifetimeDays", 90)).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
					.andExpect(status().isOk());
			assertThat(daysLeft(otherId)).isBetween(29.9, 30.1);

			// 0이면 기간이 없다. 등록된 키의 기간과 지운 키의 기록이 없어지고, 끝났던 키도 다시 등록된다
			mockMvc.perform(json(put(POLICY), Map.of("lifetimeDays", 0)).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
					.andExpect(status().isOk()).andExpect(jsonPath("$.lifetimeDays").value(0));
			mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(token)))
					.andExpect(jsonPath("$[0].expiresAt").doesNotExist());
			register(token, "같은 키", key).andExpect(status().isCreated())
					.andExpect(jsonPath("$.expiresAt").doesNotExist());
		} finally {
			jdbcTemplate.update("DELETE FROM app_setting WHERE key = 'ssh-key-lifetime-days'");
		}
	}

	private double daysLeft(int keyId) {
		return jdbcTemplate.queryForObject(
				"SELECT EXTRACT(EPOCH FROM (expires_at - now())) / 86400.0 FROM ssh_key WHERE id = ?", Double.class, keyId);
	}

	private int events(int userId, String type) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE user_id = ? AND type = ?", Integer.class,
				userId, type);
	}

	private ResultActions register(String token, String name, String publicKey) throws Exception {
		return mockMvc.perform(json(post(KEYS), Map.of("name", name, "publicKey", publicKey))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	/** 형식이 맞는 ed25519 공개 키를 새로 만든다. ed25519 공개 키는 32바이트이기만 하면 형식이 맞다. */
	private static String newEd25519Key() {
		byte[] type = "ssh-ed25519".getBytes(StandardCharsets.US_ASCII);
		byte[] key = new byte[32];
		new SecureRandom().nextBytes(key);
		ByteBuffer blob = ByteBuffer.allocate(Integer.BYTES + type.length + Integer.BYTES + key.length);
		blob.putInt(type.length).put(type).putInt(key.length).put(key);
		return "ssh-ed25519 " + Base64.getEncoder().encodeToString(blob.array());
	}
}
