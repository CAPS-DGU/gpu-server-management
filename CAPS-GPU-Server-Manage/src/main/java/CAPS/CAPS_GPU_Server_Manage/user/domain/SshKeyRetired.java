package CAPS.CAPS_GPU_Server_Manage.user.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 삭제한 SSH 키의 지문과 만료 시각. 공개 키와 이름은 남기지 않는다.
 * 같은 키를 다시 등록하면 이 만료 시각을 이어받고, 이미 지났으면 등록을 거절한다.
 */
@Entity
@Table(name = "ssh_key_retired")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SshKeyRetired {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "user_id", nullable = false)
	private Long userId;

	@Column(nullable = false, length = 100)
	private String fingerprint;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	public static SshKeyRetired of(Long userId, String fingerprint, Instant expiresAt) {
		SshKeyRetired retired = new SshKeyRetired();
		retired.userId = userId;
		retired.fingerprint = fingerprint;
		retired.expiresAt = expiresAt;
		return retired;
	}

	public void keep(Instant expiresAt) {
		this.expiresAt = expiresAt;
	}
}
