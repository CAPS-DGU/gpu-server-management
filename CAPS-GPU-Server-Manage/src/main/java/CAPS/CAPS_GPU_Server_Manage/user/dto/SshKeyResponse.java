package CAPS.CAPS_GPU_Server_Manage.user.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;

/** SSH 키 한 건(API 명세서 4.3). 공개 키 본문은 포함하지 않고 종류와 지문만 반환한다. */
public record SshKeyResponse(Long id, String name, String keyType, String fingerprint, Instant createdAt) {

	public static SshKeyResponse from(SshKey key) {
		return new SshKeyResponse(key.getId(), key.getName(), key.getKeyType(), key.getFingerprint(),
				key.getCreatedAt());
	}
}
