package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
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

	/** 다음에 시작할 때 JupyterLab을 켤지. 기본 패키지가 없는 이미지에는 JupyterLab이 없어 이 값과 관계없이 켜지지 않는다 */
	@Column(nullable = false)
	private boolean jupyter = true;

	/** 다음에 시작할 때 쓸 소프트웨어 이미지. null이면 마지막으로 실행한 이미지 그대로다. 그 이름으로 시작하면 비운다 */
	@Column(name = "image_id")
	private Long imageId;

	/** 켜져 있으면 연구실 크레딧을 쓸 수 있어도 사용자 자신의 크레딧에서 낸다. 다음에 시작할 때 적용한다 */
	@Column(name = "pay_personal", nullable = false)
	private boolean payPersonal;

	/** 켜져 있으면 keyIds에 고른 SSH 키로만 접속할 수 있다. 꺼져 있으면 계정의 모든 키다 */
	@Column(name = "restrict_keys", nullable = false)
	private boolean restrictKeys;

	/** 이 인스턴스에 접속할 수 있게 고른 SSH 키. 고른 키를 지우면 DB가 여기서도 뺀다 */
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "instance_setting_key", joinColumns = @JoinColumn(name = "ssh_username"))
	@Column(name = "ssh_key_id")
	private Set<Long> keyIds = new LinkedHashSet<>();

	/** 다음에 시작할 때 컨테이너에 넣을 환경 변수(이름 → 값) */
	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "instance_setting_env", joinColumns = @JoinColumn(name = "ssh_username"))
	@MapKeyColumn(name = "name", length = 64)
	@Column(name = "value", length = 1000)
	private Map<String, String> env = new LinkedHashMap<>();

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

	public void changeJupyter(boolean jupyter) {
		this.jupyter = jupyter;
	}

	public void changeImage(Long imageId) {
		this.imageId = imageId;
	}

	public void changePayPersonal(boolean payPersonal) {
		this.payPersonal = payPersonal;
	}

	public void changeEnv(Map<String, String> env) {
		this.env.clear();
		this.env.putAll(env);
	}

	/** 계정의 모든 키로 접속할 수 있게 한다 */
	public void allowAllKeys() {
		this.restrictKeys = false;
		this.keyIds.clear();
	}

	/** 고른 키로만 접속할 수 있게 한다 */
	public void allowOnly(Collection<Long> keyIds) {
		this.restrictKeys = true;
		this.keyIds.clear();
		this.keyIds.addAll(keyIds);
	}

	@PrePersist
	@PreUpdate
	void touch() {
		updatedAt = Instant.now();
	}
}
