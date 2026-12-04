package CAPS.CAPS_GPU_Server_Manage.node.domain;

import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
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
 * 장비(GPU 서버). 행은 관리자가 만들지 않고 서버의 연결 보고가 만든다(RunnerReportService.connect).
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

	/** 동시 인스턴스 상한. 관리자가 정하지 않았으면 측정 보고가 권고값을 넣는다. null이면 자리 계산에 상한을 적용하지 않는다 */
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

	/** 하트비트가 함께 보내는 runner 프로그램의 시작 시각과 서버의 부팅 시각(최근 값). 보고 끊김의 원인을 가리는 데 사용한다 */
	@Column(name = "runner_started_at")
	private Instant runnerStartedAt;

	@Column(name = "booted_at")
	private Instant bootedAt;

	/** runner 프로그램의 버전(하트비트가 알려 준 최근 값) */
	@Column(name = "runner_version", length = 40)
	private String runnerVersion;

	/** 자동 업데이트 상태. null이면 평소 상태이고, null이 아니면 새 인스턴스를 받지 않는다 */
	@Enumerated(EnumType.STRING)
	@Column(name = "update_state", length = 20)
	private NodeUpdateState updateState;

	/** 업데이트가 실패한 사유(runner가 보낸 문장) */
	@Column(name = "update_message", length = 300)
	private String updateMessage;

	@Column(name = "update_started_at")
	private Instant updateStartedAt;

	/** 마지막으로 업데이트를 마친 시각. 다음 업데이트까지의 간격을 여기서부터 센다 */
	@Column(name = "last_update_at")
	private Instant lastUpdateAt;

	/** 장비별 토큰의 SHA-256(16진수). 원문은 저장하지 않는다. 비어 있으면 다음 연결 보고가 새 토큰을 발급한다 */
	@Column(name = "token_hash", unique = true, length = 64)
	private String tokenHash;

	@Column(name = "token_issued_at")
	private Instant tokenIssuedAt;

	/** 서버가 처음 연결된 시각 */
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 서버가 처음 연결했다. 등록 대기(DISCOVERED) 장비를 만든다. 이름은 서버의 호스트 이름이고, 같은 이름의 장비가 있으면 호출하는 쪽이 뒤에 번호를 붙여 넘긴다. */
	public static Node discovered(String machineId, String name, String host, Instant now) {
		Node node = new Node();
		node.machineId = machineId;
		node.name = name;
		node.host = host;
		node.status = NodeStatus.DISCOVERED;
		node.lastHeartbeatAt = now;
		return node;
	}

	/** 연결 보고의 값으로 서버 정보를 바꾼다. 상태, 이름, 소유 연구실, 동시 인스턴스 상한은 그대로 둔다. */
	public void recordConnect(String host, String driverVersion, Integer cpuCores, Integer ramMib, Integer diskGb,
			String reportedGpus, Instant now) {
		this.host = host;
		if (driverVersion != null) {
			this.driverVersion = driverVersion;
		}
		if (cpuCores != null) {
			this.cpuCores = cpuCores;
		}
		if (ramMib != null) {
			this.ramMib = ramMib;
		}
		if (diskGb != null) {
			this.diskGb = diskGb;
		}
		this.reportedGpus = reportedGpus;
		this.lastHeartbeatAt = now;
	}

	/** 장비별 토큰을 발급했다. 원문이 아니라 해시를 받는다 */
	public void issueToken(String tokenHash, Instant now) {
		this.tokenHash = tokenHash;
		this.tokenIssuedAt = now;
	}

	/** 장비별 토큰을 무효로 한다. 이전 토큰으로 오는 보고는 401이 되고, 다음 연결 보고가 새 토큰을 받는다 */
	public void revokeToken() {
		this.tokenHash = null;
		this.tokenIssuedAt = null;
	}

	public boolean hasToken() {
		return tokenHash != null;
	}

	/**
	 * 측정 결과를 반영한다. 측정 중(PENDING)인 장비만 받는다. 운영 전(READY)이 되고, 동시 인스턴스 상한은 관리자가 정한 값이 없을 때만 권고값으로 채운다.
	 */
	public void calibrated(String driverVersion, Integer cpuCores, Integer ramMib, Integer diskGb,
			Integer recommendedMaxInstances, Instant now) {
		requirePending();
		this.status = NodeStatus.READY;
		this.calibratedAt = now;
		if (driverVersion != null) {
			this.driverVersion = driverVersion;
		}
		if (cpuCores != null) {
			this.cpuCores = cpuCores;
		}
		if (ramMib != null) {
			this.ramMib = ramMib;
		}
		if (diskGb != null) {
			this.diskGb = diskGb;
		}
		if (maxInstances == null && recommendedMaxInstances != null && recommendedMaxInstances > 0) {
			this.maxInstances = recommendedMaxInstances;
		}
	}

	/** 측정에 실패했다. 측정 중(PENDING)인 장비만 받는다 */
	public void calibrationFailed() {
		requirePending();
		this.status = NodeStatus.CALIBRATION_FAILED;
	}

	private void requirePending() {
		if (status != NodeStatus.PENDING) {
			throw new ApiException(ErrorCode.INVALID_NODE_STATE, "측정 중인 장비만 측정 결과를 보고할 수 있습니다.");
		}
	}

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

	/** 하트비트를 받았다. runner가 보내지 않은 값(예전 runner)은 그대로 둔다 */
	public void heartbeat(Instant now, Instant runnerStartedAt, Instant bootedAt) {
		this.lastHeartbeatAt = now;
		if (runnerStartedAt != null) {
			this.runnerStartedAt = runnerStartedAt;
		}
		if (bootedAt != null) {
			this.bootedAt = bootedAt;
		}
	}

	public void recordRunnerVersion(String version) {
		if (version != null && !version.isBlank()) {
			this.runnerVersion = version.strip();
		}
	}

	/** 업데이트 중이거나 업데이트에 실패해 새 인스턴스를 받지 않는지 */
	public boolean isUpdateBlocked() {
		return updateState != null;
	}

	public boolean isUpdating() {
		return updateState == NodeUpdateState.UPDATING;
	}

	public void beginUpdate(Instant now) {
		this.updateState = NodeUpdateState.UPDATING;
		this.updateMessage = null;
		this.updateStartedAt = now;
	}

	/**
	 * 업데이트를 마쳤다. note는 마쳤지만 사람이 볼 일이 남았을 때 Runner가 보낸 말이다(예: 새 커널에 NVIDIA 모듈이 없어 재부팅을
	 * 미룸). 다음 업데이트를 시작할 때까지 남는다.
	 */
	public void finishUpdate(Instant now, String note) {
		this.updateState = null;
		this.updateMessage = clipMessage(note);
		this.updateStartedAt = null;
		this.lastUpdateAt = now;
	}

	private static String clipMessage(String message) {
		if (message == null || message.isBlank()) {
			return null;
		}
		String text = message.strip();
		return text.substring(0, Math.min(text.length(), 300));
	}

	public void failUpdate(String message) {
		this.updateState = NodeUpdateState.FAILED;
		this.updateMessage = clipMessage(message);
	}

	/** 아무것도 바꾸지 못하고 그만둔 업데이트. 장비는 바로 다시 인스턴스를 받는다 */
	public void abortUpdate() {
		this.updateState = null;
		this.updateMessage = null;
		this.updateStartedAt = null;
	}

	/**
	 * 관리자가 확인하고 해제한다. 장비가 다시 인스턴스를 받는다. 실패한 업데이트는 언제나, 진행 중인 업데이트는
	 * 시작한 지 2시간이 지나도 끝나지 않았을 때만(Runner가 돌아오지 않은 경우) 해제할 수 있다
	 */
	public void clearUpdateFailure(Instant now) {
		if (updateState == null) {
			throw new ApiException(ErrorCode.INVALID_NODE_STATE, "업데이트 중이거나 업데이트에 실패한 장비가 아닙니다.");
		}
		if (updateState == NodeUpdateState.UPDATING && updateStartedAt != null
				&& updateStartedAt.isAfter(now.minusSeconds(2 * 60 * 60))) {
			throw new ApiException(ErrorCode.INVALID_NODE_STATE, "업데이트가 진행 중입니다. 2시간이 지나도 끝나지 않으면 해제할 수 있습니다.");
		}
		this.updateState = null;
		this.updateMessage = null;
		this.updateStartedAt = null;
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
