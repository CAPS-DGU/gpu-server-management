package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 인스턴스 설정. 접속 이름마다 하나이고, 같은 이름으로 인스턴스를 다시 시작해도 이어진다(홈과 수명이 같다).
 * 행이 없으면 기본값이다. 홈을 지우면 함께 지운다.
 */
@Entity
@Table(name = "instance_setting")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InstanceSetting {

	/** 접속 이름 */
	@Id
	@Column(name = "ssh_username", length = 45)
	private String sshUsername;

	/** 사용자가 적어 둔 메모. 없으면 null */
	@Column(length = 200)
	private String memo;

	/** 삭제 방지. 켜져 있으면 소유자가 인스턴스와 홈을 지울 수 없다 */
	@Column(name = "delete_protected", nullable = false)
	private boolean deleteProtected;

	/** 실행을 시작한 뒤 자동으로 중지하기까지의 시간. 꺼져 있으면 null */
	@Column(name = "auto_stop_hours")
	private Integer autoStopHours;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public static InstanceSetting of(String sshUsername) {
		InstanceSetting setting = new InstanceSetting();
		setting.sshUsername = sshUsername;
		return setting;
	}

	public void changeMemo(String memo) {
		this.memo = memo;
	}

	public void changeDeleteProtected(boolean deleteProtected) {
		this.deleteProtected = deleteProtected;
	}

	public void changeAutoStopHours(Integer autoStopHours) {
		this.autoStopHours = autoStopHours;
	}

	@PrePersist
	@PreUpdate
	void touch() {
		updatedAt = Instant.now();
	}
}
