package CAPS.CAPS_GPU_Server_Manage.twofactor.domain;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 2단계 로그인 복구 코드. 인증 앱을 잃었을 때 한 번씩 쓴다. 해시(SHA-256)만 저장한다 */
@Entity
@Table(name = "user_recovery_code")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecoveryCode {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id")
	private User user;

	@Column(name = "code_hash", nullable = false, length = 64)
	private String codeHash;

	@Column(name = "used_at")
	private Instant usedAt;

	public static RecoveryCode of(User user, String codeHash) {
		RecoveryCode code = new RecoveryCode();
		code.user = user;
		code.codeHash = codeHash;
		return code;
	}

	public void use(Instant now) {
		this.usedAt = now;
	}
}
