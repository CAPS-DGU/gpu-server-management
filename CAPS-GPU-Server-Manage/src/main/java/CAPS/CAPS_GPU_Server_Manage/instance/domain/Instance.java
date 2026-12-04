package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import java.math.BigDecimal;
import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath;
import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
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
 * 인스턴스. 사용자가 티어와 이미지를 선택해 만든 실행 환경 하나다.
 * 티어의 가용 크기, 요율, 디스크 할당량과 이미지의 주소는 만들 때 복사해 둔다. 티어나 이미지를 나중에 수정해도 이미 만든 인스턴스의 값은 바뀌지 않는다.
 * 배치된 카드와 메모리 제한값은 Runner가 배치를 보고할 때 채워진다. 그 전에는 비어 있다.
 * 행은 삭제하지 않는다. 끝난 인스턴스도 이력으로 남고, 같은 접속 이름으로 새로 만들면 기존 홈 디렉터리를 이어받는다.
 * 수정할 때는 바뀐 컬럼만 저장한다(@DynamicUpdate). 한 요청이 일부 컬럼만 바꿀 때, 그사이 다른 요청이 바꾼 컬럼을 이전 값으로 덮어쓰지 않는다.
 */
@Entity
@Table(name = "instance")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Instance {

	/** 사용자 uid의 시작값. Runner는 10000 미만의 uid를 거절한다 */
	public static final int UID_BASE = 10000;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 소유자 */
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	/** 이 인스턴스의 사용분을 내는 연구실. null이면 사용자 자신의 크레딧에서 낸다. 만들 때 정하고 바뀌지 않는다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "paid_lab_id", updatable = false)
	private CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab paidLab;

	/** 연구실이 더 내지 않게 되는 시각(구성원에서 빠진 경우). 이 시각에 플랫폼이 중지한다. 없으면 null */
	@Column(name = "pay_ends_at")
	private Instant payEndsAt;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "tier_id", nullable = false, updatable = false)
	private Tier tier;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "image_id", nullable = false, updatable = false)
	private Image image;

	/** 인스턴스가 배치된 그래픽카드. Runner가 배치를 보고하기 전에는 비어 있다. 장비는 카드에서 찾는다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "gpu_id")
	private Gpu gpu;

	/** 여러 카드를 쓰는 인스턴스의 나머지 카드 id(같은 장비). 카드 한 장이면 비어 있다 */
	@jakarta.persistence.ElementCollection(fetch = FetchType.LAZY)
	@jakarta.persistence.CollectionTable(name = "instance_gpu", joinColumns = @JoinColumn(name = "instance_id"))
	@Column(name = "gpu_id")
	private java.util.Set<Long> extraGpuIds = new java.util.LinkedHashSet<>();

	/** 인스턴스 이름. null이면 기본 인스턴스다 */
	@Column(length = 20, updatable = false)
	private String name;

	/** 접속 이름. 학번(기본 인스턴스) 또는 학번-이름. 활성 인스턴스끼리는 중복되지 않는다(DB의 부분 유니크 인덱스) */
	@Column(name = "ssh_username", nullable = false, updatable = false, length = 45)
	private String sshUsername;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private InstanceStatus status;

	@Enumerated(EnumType.STRING)
	@Column(name = "end_reason", length = 30)
	private EndReason endReason;

	/** 사유 상세. 시작 실패 원인이나 관리자가 입력한 강제 종료 사유 */
	@Column(name = "end_message", length = 500)
	private String endMessage;

	/** 메모리 제한값(MiB). 가용 크기에 배치된 카드 모델의 손실을 더한 값이고, 배치 전에는 비어 있다 */
	@Column(name = "vram_limit_mib")
	private Integer vramLimitMib;

	/** 배치된 자리의 연산 상한(%). 배치 전이거나 연산 제한을 끈 티어면 비어 있다 */
	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "compute_limit_pct")
	private Integer computeLimitPct;

	/** 만들 때 복사해 둔 티어의 가용 크기 */
	@Column(name = "usable_mib", nullable = false, updatable = false)
	private int usableMib;

	/** 만들 때 복사해 둔 티어의 요율 */
	@Column(name = "credit_per_hour", nullable = false, updatable = false, precision = 8, scale = 2)
	private BigDecimal creditPerHour;

	/** 만들 때 복사해 둔 티어의 디스크 할당량(GB) */
	@Column(name = "disk_quota_gb", nullable = false, updatable = false)
	private int diskQuotaGb;

	/** 만들 때 복사해 둔 이미지의 레지스트리 주소. Runner에는 이 값을 전달한다 */
	@Column(name = "image_reference", nullable = false, updatable = false, length = 255)
	private String imageReference;

	/** 웹 도구 스위치. 주피터는 켜진 채로, 텐서보드는 꺼진 채로 시작한다 */
	@Column(name = "jupyter_enabled", nullable = false)
	private boolean jupyterEnabled;

	@Column(name = "tensorboard_enabled", nullable = false)
	private boolean tensorboardEnabled;

	/** 시스템 초기화. 만들 때 홈의 요청을 복사하며, Runner가 시작하기 전에 저장해 둔 시스템 변경 내용을 지운다 */
	@Column(name = "system_reset", nullable = false)
	private boolean systemReset;

	/** 시작할 때 저장해 둔 시스템 변경 내용에 일어난 일. Runner가 시스템을 보존하지 않는 인스턴스는 null */
	@Enumerated(EnumType.STRING)
	@Column(name = "system_start", length = 20)
	private SystemOutcome systemStart;

	/** 끝날 때 시스템 변경 내용에 일어난 일. 실행 중이거나 Runner가 시스템을 보존하지 않는 인스턴스는 null */
	@Enumerated(EnumType.STRING)
	@Column(name = "system_end", length = 20)
	private SystemOutcome systemEnd;

	/** 웹 도구에 접속할 때 사용하는 토큰. 만들 때 발급해 Runner에 전달한다 */
	@Column(name = "jupyter_token", updatable = false, length = 64)
	private String jupyterToken;

	/** 역방향 터널 포트(EC2 루프백). 배치될 때 정해지고, SSH 게이트웨이가 이 포트로 사용자를 보낸다 */
	@Column(name = "tunnel_port")
	private Integer tunnelPort;

	/** JupyterLab의 역방향 터널 포트(EC2 루프백). 노트북을 켠 인스턴스가 배치될 때 정해지고, 노트북 프록시가 이 포트로 보낸다 */
	@Column(name = "notebook_tunnel_port")
	private Integer notebookTunnelPort;

	/** 호스트 NVML로 잰 GPU 메모리 사용량과 최댓값(MiB). Runner가 하트비트로 알린다 */
	@Column(name = "vram_used_mib")
	private Integer vramUsedMib;

	@Column(name = "vram_peak_mib")
	private Integer vramPeakMib;

	@Column(name = "usage_reported_at")
	private Instant usageReportedAt;

	/** Runner가 실행 보고와 함께 보내는 내부 라우팅 정보(JSON 문자열) */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "access_info")
	private String accessInfo;

	/** 요청 시각 */
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** 실행 시간 제한의 종료 예고를 보낸 시각(한 번만 보낸다) */
	@Column(name = "run_limit_warned_at")
	private Instant runLimitWarnedAt;

	/** 장비의 보고가 끊겨 과금하지 않은 시간(초). 정산할 때 기록한다 */
	@Column(name = "unbilled_seconds", nullable = false)
	private long unbilledSeconds;

	/** 실행을 시작한 시각. 이때부터 과금한다 */
	@Column(name = "started_at")
	private Instant startedAt;

	/** 끝난 시각. 이때까지 과금한다 */
	@Column(name = "ended_at")
	private Instant endedAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 생성 요청을 접수한 인스턴스. 이때 티어와 이미지에서 사양을 복사한다. name이 null이면 기본 인스턴스다. */
	public static Instance request(User user, Tier tier, Image image, String name, String jupyterToken) {
		Instance instance = new Instance();
		instance.user = user;
		instance.tier = tier;
		instance.image = image;
		instance.name = name;
		instance.sshUsername = sshUsernameOf(user.getStudentNo(), name);
		instance.status = InstanceStatus.REQUESTED;
		instance.usableMib = tier.getUsableMib();
		instance.creditPerHour = tier.getCreditPerHour();
		instance.diskQuotaGb = tier.getDiskQuotaGb();
		instance.imageReference = image.getReference();
		// 기본 패키지가 없는 이미지에는 JupyterLab이 없다
		instance.jupyterEnabled = image.isWithPackages();
		instance.tensorboardEnabled = false;
		instance.jupyterToken = jupyterToken;
		return instance;
	}

	/** 접속 이름. 기본 인스턴스는 학번, 이름이 있으면 학번-이름이다. */
	public static String sshUsernameOf(String studentNo, String name) {
		return name == null ? studentNo : studentNo + "-" + name;
	}

	/**
	 * 상태를 바꾸고 전이에 따른 값을 함께 기록한다. 현재 상태에서 허용되지 않는 전이면 아무것도 바꾸지 않고 false를 반환한다.
	 * 호출하는 곳은 InstanceService.transit 하나뿐이다. 행을 잠근 뒤에 호출한다.
	 */
	public boolean apply(InstanceTransition transition) {
		if (!transition.allowedFrom(status)) {
			return false;
		}
		switch (transition.to()) {
			case PROVISIONING -> {
				InstanceTransition.Placement placement = transition.placement();
				gpu = placement.gpu();
				extraGpuIds.clear();
				placement.extraGpus().forEach(extra -> extraGpuIds.add(extra.getId()));
				vramLimitMib = placement.vramLimitMib();
				computeLimitPct = placement.computeLimitPct();
				tunnelPort = placement.tunnelPort();
				notebookTunnelPort = placement.notebookTunnelPort();
			}
			case RUNNING -> {
				accessInfo = transition.accessInfo();
				startedAt = transition.occurredAt();
			}
			case STOPPING -> {
				endReason = transition.endReason();
				endMessage = transition.endMessage();
			}
			default -> {
				// 끝나는 전이
				if (status == InstanceStatus.STOPPING && transition.to() == InstanceStatus.STOPPED) {
					// 요청해 둔 종료가 끝났다. 요청할 때 기록한 사유와 내용(관리자의 강제 종료 사유)을 그대로 둔다.
					// 전이의 endMessage는 기록해 둔 내용이 없을 때만 기록한다
					if (endMessage == null) {
						endMessage = transition.endMessage();
					}
				} else {
					// 사유가 바뀌면 내용도 함께 바꾼다. 종료 중에 상실된 인스턴스에 강제 종료 사유가 남지 않게 한다
					endReason = transition.endReason();
					endMessage = transition.endMessage();
				}
				endedAt = transition.occurredAt();
			}
		}
		status = transition.to();
		return true;
	}

	public boolean isActive() {
		return status.isActive();
	}

	/** 실행 중에 접속 정보가 바뀌었다(웹 도구를 켜거나 터널을 다시 열었다). 상태는 그대로다 */
	public void changeAccessInfo(String accessInfo) {
		this.accessInfo = accessInfo;
	}

	/** Runner가 하트비트로 알린 GPU 메모리 사용량 */
	public void recordUsage(Integer usedMib, Integer peakMib, Instant at) {
		this.vramUsedMib = usedMib;
		if (peakMib != null && (vramPeakMib == null || peakMib > vramPeakMib)) {
			this.vramPeakMib = peakMib;
		}
		this.usageReportedAt = at;
	}

	/** 리눅스 uid. 어느 장비에서 실행해도 홈 디렉터리 파일의 소유자가 같도록 사용자 id로 정한다 */
	public int uid() {
		return uidOf(user.getId());
	}

	public static int uidOf(Long userId) {
		return UID_BASE + Math.toIntExact(userId);
	}

	public boolean isOwnedBy(Long userId) {
		return user.getId().equals(userId);
	}

	/**
	 * 이 인스턴스가 사용한 크레딧. 실행을 시작했고 아직 끝나지 않았으면(종료 중 포함) 지금까지, 끝났으면 끝난 시각까지이고(끝날 때의 정산 금액과 같다), 실행된 적이 없으면 0이다.
	 * 식은 CreditMath에 있다.
	 */
	public BigDecimal accruedCredit(Instant now) {
		return CreditMath.usage(creditPerHour, startedAt, endedAt != null ? endedAt : now);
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

	/** 정산할 때 과금하지 않은 시간(보고가 끊긴 시간)을 남긴다 */
	public void recordUnbilledSeconds(long seconds) {
		this.unbilledSeconds = Math.max(seconds, 0);
	}

	public void markRunLimitWarned(Instant now) {
		this.runLimitWarnedAt = now;
	}

	/** 사용자가 시스템 초기화를 요청해 둔 홈으로 만들었다 */
	/** 사용분을 연구실 크레딧에서 낸다. 만들 때만 정한다 */
	public void payByLab(CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab) {
		this.paidLab = lab;
	}

	/** 연구실이 at까지만 낸다(구성원에서 빠졌다). 이미 정해져 있으면 그대로 둔다 */
	public void endLabPayAt(Instant at) {
		if (this.paidLab != null && this.payEndsAt == null) {
			this.payEndsAt = at;
		}
	}

	public void resetSystem() {
		this.systemReset = true;
	}

	/** Runner가 알린 시스템 변경 내용의 결과. 시작할 때의 것과 끝날 때의 것을 따로 둔다 */
	public void recordSystem(SystemOutcome outcome) {
		if (outcome.atStart()) {
			this.systemStart = outcome;
		} else {
			this.systemEnd = outcome;
		}
	}

	/** 인스턴스 설정에서 JupyterLab을 껐다: 이 실행에서는 켜지 않는다 */
	public void disableJupyter() {
		this.jupyterEnabled = false;
	}

	/** 중지 시각이 바뀌었다(자동 중지 설정 변경): 예고를 다시 보낼 수 있게 한다 */
	public void clearRunLimitWarned() {
		this.runLimitWarnedAt = null;
	}
}
