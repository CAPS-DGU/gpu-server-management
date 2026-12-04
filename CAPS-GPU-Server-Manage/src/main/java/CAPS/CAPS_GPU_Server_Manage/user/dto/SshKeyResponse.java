package CAPS.CAPS_GPU_Server_Manage.user.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		등록한 SSH 키. 공개 키 본문은 포함하지 않는다.
		`keyType`은 키 종류(예: `ssh-ed25519`), `fingerprint`는 `ssh-keygen -l`이 출력하는 `SHA256:…` 형식의 지문이다.
		`expiresAt`은 사용 기간이 끝나는 시각이고 기간이 없으면 `null`이다. 이 시각이 지난 키는 접속에 쓰이지 않는다.""")
public record SshKeyResponse(Long id, String name, String keyType, String fingerprint, Instant createdAt,
		Instant expiresAt) {

	public static SshKeyResponse from(SshKey key) {
		return new SshKeyResponse(key.getId(), key.getName(), key.getKeyType(), key.getFingerprint(),
				key.getCreatedAt(), key.getExpiresAt());
	}
}
