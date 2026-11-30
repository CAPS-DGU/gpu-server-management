package CAPS.CAPS_GPU_Server_Manage.setting.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 관리자가 화면에서 바꾸는 설정 하나(키와 문자열 값). 배포 설정(.env)과 달리 다시 시작하지 않고 바뀐다 */
@Entity
@Table(name = "app_setting")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppSetting {

	@Id
	@Column(length = 50)
	private String key;

	@Column(nullable = false, length = 200)
	private String value;

	@Column(name = "updated_by")
	private Long updatedBy;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public static AppSetting of(String key, String value, Long adminId, Instant now) {
		AppSetting s = new AppSetting();
		s.key = key;
		s.change(value, adminId, now);
		return s;
	}

	public void change(String value, Long adminId, Instant now) {
		this.value = value;
		this.updatedBy = adminId;
		this.updatedAt = now;
	}
}
