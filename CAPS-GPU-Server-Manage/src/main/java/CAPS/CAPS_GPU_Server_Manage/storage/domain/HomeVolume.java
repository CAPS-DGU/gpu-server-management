package CAPS.CAPS_GPU_Server_Manage.storage.domain;

import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 사용자 홈. NAS에 접속 이름마다 하나씩 있는 디스크 이미지이고, 그 이름의 인스턴스가 실행되는 장비에서 마운트된다.
 * 이미지는 Runner가 만들고 지운다. 백엔드는 크기, 사용량, 마지막 사용 시각, 삭제 요청을 기록한다.
 * 삭제된 홈의 행은 남겨 두고, 같은 접속 이름으로 다시 만들면 빈 홈으로 다시 쓴다.
 * 소유자의 계정을 삭제하면 소유자가 없는 채로 삭제가 요청되고, Runner가 이미지를 지웠다고 알리면 행도 지운다.
 */
@Entity
@Table(name = "home_volume")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class HomeVolume {

	/** 접속 이름. 홈 이미지의 파일 이름이기도 하다 */
	@Id
	@Column(name = "ssh_username", length = 45)
	private String sshUsername;

	/** 소유자. 계정이 삭제되어 이미지가 지워지기를 기다리는 홈에는 없다(null) */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "user_id")
	private User user;

	/** 이미지 크기(GB). 그 이름으로 만든 인스턴스의 디스크 할당량 중 가장 큰 값이다 */
	@Column(name = "size_gb", nullable = false)
	private int sizeGb;

	@Column(name = "used_mib")
	private Integer usedMib;

	@Column(name = "total_mib")
	private Integer totalMib;

	/** 마지막으로 인스턴스가 이 홈을 쓴 시각. 보존 기간은 이 시각부터 센다 */
	@Column(name = "last_used_at")
	private Instant lastUsedAt;

	/** Runner가 이 이름의 시스템 변경 내용(sudo로 홈 밖에 설치하거나 바꾼 것)을 보존한다고 보고한 적이 있다 */
	@Column(name = "system_kept", nullable = false)
	private boolean systemKept;

	/** 마지막으로 저장한 시스템 변경 내용의 크기(압축 전, 바이트)와 시각. 저장한 것이 없으면 null */
	@Column(name = "system_bytes")
	private Long systemBytes;

	@Column(name = "system_saved_at")
	private Instant systemSavedAt;

	/** 사용자가 시스템 초기화를 요청했다. 다음에 시작한 인스턴스가 실행되면 꺼진다 */
	@Column(name = "system_reset", nullable = false)
	private boolean systemReset;

	@Column(name = "delete_requested_at")
	private Instant deleteRequestedAt;

	@Column(name = "deleted_at")
	private Instant deletedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public static HomeVolume of(User user, String sshUsername, int sizeGb, Instant now) {
		HomeVolume home = new HomeVolume();
		home.user = user;
		home.sshUsername = sshUsername;
		home.sizeGb = sizeGb;
		home.lastUsedAt = now;
		return home;
	}

	/**
	 * 이 홈으로 인스턴스를 만들었다. 크기는 커지기만 하고, 삭제 요청은 취소된다.
	 * 이미 지운 홈이면 빈 홈으로 다시 시작한다(Runner가 이미지를 새로 만든다).
	 */
	public void reuse(int sizeGb, Instant now) {
		if (deletedAt != null) {
			this.sizeGb = sizeGb;
			this.usedMib = null;
			this.totalMib = null;
			this.deletedAt = null;
			clearSystem();
		} else {
			this.sizeGb = Math.max(this.sizeGb, sizeGb);
		}
		this.deleteRequestedAt = null;
		this.lastUsedAt = now;
	}

	public void recordUsage(Integer usedMib, Integer totalMib, Instant now) {
		this.usedMib = usedMib;
		this.totalMib = totalMib;
		this.lastUsedAt = now;
	}

	/** 인스턴스가 실행됐다. 초기화를 요청해 둔 채로 시작했으면 저장해 둔 것은 Runner가 지웠다 */
	public void systemStarted(boolean reset) {
		this.systemKept = true;
		if (reset) {
			this.systemReset = false;
			this.systemBytes = null;
			this.systemSavedAt = null;
		}
	}

	public void systemSaved(long bytes, Instant at) {
		this.systemKept = true;
		this.systemBytes = bytes;
		this.systemSavedAt = at;
	}

	public void requestSystemReset(boolean reset) {
		this.systemReset = reset;
	}

	private void clearSystem() {
		this.systemKept = false;
		this.systemBytes = null;
		this.systemSavedAt = null;
		this.systemReset = false;
	}

	public void requestDelete(Instant now) {
		if (deletedAt == null && deleteRequestedAt == null) {
			this.deleteRequestedAt = now;
		}
	}

	/** 소유자의 계정이 삭제된다: 삭제를 요청하고 소유자를 비운다 */
	public void release(Instant now) {
		requestDelete(now);
		this.user = null;
	}

	public void markDeleted(Instant now) {
		this.deletedAt = now;
		this.usedMib = null;
		this.totalMib = null;
		clearSystem();
	}

	public boolean isDeleted() {
		return deletedAt != null;
	}

	@PrePersist
	void onCreate() {
		Instant now = Instant.now();
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	void onUpdate() {
		updatedAt = Instant.now();
	}
}
