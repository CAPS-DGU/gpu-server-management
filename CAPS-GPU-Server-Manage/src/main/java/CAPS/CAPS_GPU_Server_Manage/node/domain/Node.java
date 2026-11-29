package CAPS.CAPS_GPU_Server_Manage.node.domain;

import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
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
 * 장비(GPU 서버). 행은 관리자가 만들지 않고 서버의 연결 보고가 만든다(RunnerReportService.connect, 아직 구현하지 않았다).
 * 그 뒤 관리자가 등록하고, 측정이 끝나고, 운영을 시작해야 사용자에게 열린다.
 * 수정할 때는 바뀐 컬럼만 저장한다(@DynamicUpdate). 관리자의 수정이 그사이 들어온 보고 시각을 예전 값으로 되돌리지 않는다.
 */
@Entity
@Table(name = "node")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Node {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 장비 이름. 연결 직후에는 서버의 호스트 이름이 들어 있고, 관리자가 등록할 때 정한다. 중복될 수 없다 */
	@Column(nullable = false, unique = true, length = 50)
	private String name;

	/** 서버를 식별하는 값. 같은 서버가 다시 연결해도 같은 장비로 이어진다 */
	@Column(name = "machine_id", nullable = false, unique = true, updatable = false, length = 64)
	private String machineId;

	/** 서버가 알려 준 주소. 관리자가 수정하는 값이 아니다 */
	@Column(nullable = false, length = 100)
	private String host;

	/** 소유 연구실. 관리자가 등록할 때 정한다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "lab_id")
	private Lab lab;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private NodeStatus status;

	@Column(name = "cpu_cores")
	private Integer cpuCores;

	@Column(name = "ram_mib")
	private Integer ramMib;

	@Column(name = "disk_gb")
	private Integer diskGb;

	/** 동시 인스턴스 상한. 관리자가 정하지 않았으면 측정 보고가 권고값을 넣는다(아직 구현하지 않았다). null이면 자리 계산에 상한을 적용하지 않는다 */
	@Column(name = "max_instances")
	private Integer maxInstances;

	@Column(name = "driver_version", length = 30)
	private String driverVersion;

	/** 서버가 알려 준 그래픽카드 요약. 측정 전에는 카드 행이 없어 화면에 이 값을 표시한다 */
	@Column(name = "reported_gpus", length = 200)
	private String reportedGpus;

	@Column(name = "registered_at")
	private Instant registeredAt;

	@Column(name = "calibrated_at")
	private Instant calibratedAt;

	/** 마지막 보고 시각. 온라인인지는 이 값으로 판정한다(isOnline) */
	@Column(name = "last_heartbeat_at")
	private Instant lastHeartbeatAt;

	/** 서버가 처음 연결된 시각 */
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 등록 대기 장비를 등록한다. 이름과 소유 연구실을 정하고 측정을 기다린다. */
	public void register(String name, Lab lab, Instant now) {
		this.status = status.after(NodeStatus.Action.REGISTER);
		this.name = name;
		this.lab = lab;
		this.registeredAt = now;
	}

	/** 현재 상태에서 허용되는 작업인지만 확인한다. 허용되지 않으면 409 예외를 던진다. 다른 조건보다 상태를 먼저 확인할 때 사용한다. */
	public void requireCan(NodeStatus.Action action) {
		status.after(action);
	}

	/** 재측정, 운영 시작, 비우기, 비우기 해제에 따라 상태를 바꾼다. 현재 상태에서 허용되지 않으면 409 예외를 던진다. */
	public void apply(NodeStatus.Action action) {
		this.status = status.after(action);
	}

	public void rename(String name) {
		this.name = name;
	}

	/** 소유 연구실을 바꾼다. null이면 소유 없음 */
	public void changeLab(Lab lab) {
		this.lab = lab;
	}

	public void changeMaxInstances(int maxInstances) {
		this.maxInstances = maxInstances;
	}

	/** 마지막 보고가 offlineSeconds초 안에 있었는지. 응답의 online, 운영 시작, 빈 자리 계산이 같은 판정을 사용한다 */
	public boolean isOnline(Instant now, int offlineSeconds) {
		return lastHeartbeatAt != null && lastHeartbeatAt.isAfter(now.minusSeconds(offlineSeconds));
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
