package CAPS.CAPS_GPU_Server_Manage.user;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 2단계(SSH 키)의 "끝났다는 기준": 내 키의 목록·등록·삭제를 실제 PostgreSQL에서 확인한다. */
class SshKeyIntegrationTest extends IntegrationTestSupport {

	private static final String KEYS = "/api/v1/users/me/ssh-keys";

	/** ssh-keygen으로 만든 시험용 키와, ssh-keygen -lf 가 보여 준 그 키의 지문 */
	private static final String PUBLIC_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJRM3Xd0OJ4BZsSlsX6R2YYs3uSjaxgbUqtQhlKi4B4z";
	private static final String FINGERPRINT = "SHA256:/TP9f+Ml1KCPfjSlO3zIgrZTbeNJwI4nJRzOH69p7S8";

	@Test
	@DisplayName("키 등록 → 목록과 내 정보에 반영 → 같은 키는 거절 → 삭제")
	void registerListDelete() throws Exception {
		insertUser("keyowner", "STUDENT", "ACTIVE", false);
		String token = accessToken(login("keyowner", PASSWORD));

		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));

		// 등록: 종류와 지문을 계산해 돌려준다. 공개 키 본문은 응답에 넣지 않는다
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

		// 삭제하면 목록에서 빠지고, 이미 지운 키는 없는 키다
		mockMvc.perform(delete(KEYS + "/{id}", keyId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isNoContent());
		mockMvc.perform(delete(KEYS + "/{id}", keyId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(jsonPath("$.sshKeyCount").value(0));
	}

	@Test
	@DisplayName("공개 키가 아니면 400 SSH_KEY_INVALID, 이름이 비면 어느 필드인지 알려 주고, 아무것도 저장하지 않는다")
	void rejectsInvalidInput() throws Exception {
		insertUser("keycheck", "STUDENT", "ACTIVE", false);
		String token = accessToken(login("keycheck", PASSWORD));

		register(token, "노트북", "ssh-dss AAAAB3NzaC1kc3M= old@key")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("SSH_KEY_INVALID"));
		register(token, "노트북", "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXk=\n-----END OPENSSH PRIVATE KEY-----")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("SSH_KEY_INVALID"));
		register(token, " ", PUBLIC_KEY)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.fieldErrors[0].field").value("name"));

		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(jsonPath("$.length()").value(0));
		// 로그인하지 않으면 볼 수 없다
		mockMvc.perform(get(KEYS))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
	}

	@Test
	@DisplayName("키는 10개까지 등록되고, 남의 키는 목록에 보이지 않으며 지울 수도 없다")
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

		// 다른 사용자에게는 보이지 않고, 지우려 하면 없는 키로 답한다
		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(other)))
				.andExpect(jsonPath("$.length()").value(0));
		mockMvc.perform(delete(KEYS + "/{id}", firstId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(get(KEYS).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
				.andExpect(jsonPath("$.length()").value(10))
				.andExpect(jsonPath("$[0].id").value(firstId));

		// 하나를 지우면 그만큼 다시 등록할 수 있다
		mockMvc.perform(delete(KEYS + "/{id}", firstId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
				.andExpect(status().isNoContent());
		register(owner, "키 11", newEd25519Key()).andExpect(status().isCreated());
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
