package CAPS.CAPS_GPU_Server_Manage.user.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 사용자가 등록한 SSH 공개 키. 인스턴스에 접속할 때 이 키로 본인을 확인한다. */
@Entity
@Table(name = "ssh_key")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SshKey {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "user_id", nullable = false)
	private Long userId;

	/** 사용자가 붙인 이름. 예: 노트북 */
	@Column(nullable = false, length = 50)
	private String name;

	/** "종류 본문 설명" 한 줄. 접속을 허용할 키 목록(authorized_keys)에 그대로 기록된다 */
	@Column(name = "public_key", nullable = false, columnDefinition = "text")
	private String publicKey;

	/** SHA256:… 형식의 지문. 한 사용자 안에서 중복되지 않는다 */
	@Column(nullable = false, length = 100)
	private String fingerprint;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** 이 시각부터 접속에 쓰이지 않는다. null이면 기간이 없다 */
	@Column(name = "expires_at")
	private Instant expiresAt;

	/** 곧 끝난다고 알린 시각, 끝났다고 알린 시각. 한 번씩만 알리기 위해 둔다 */
	@Column(name = "expiry_warned_at")
	private Instant expiryWarnedAt;

	@Column(name = "expiry_notified_at")
	private Instant expiryNotifiedAt;

	public static SshKey of(Long userId, String name, SshPublicKey key, Instant expiresAt) {
		SshKey sshKey = new SshKey();
		sshKey.userId = userId;
		sshKey.name = name;
		sshKey.publicKey = key.line();
		sshKey.fingerprint = key.fingerprint();
		sshKey.expiresAt = expiresAt;
		return sshKey;
	}

	public boolean isExpired(Instant now) {
		return expiresAt != null && !expiresAt.isAfter(now);
	}

	public void markExpiryWarned(Instant now) {
		this.expiryWarnedAt = now;
	}

	public void markExpiryNotified(Instant now) {
		this.expiryNotifiedAt = now;
	}

	/** 키 종류. 따로 저장하지 않고 공개 키 한 줄의 첫 단어에서 읽는다. */
	public String getKeyType() {
		return publicKey.substring(0, publicKey.indexOf(' '));
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
