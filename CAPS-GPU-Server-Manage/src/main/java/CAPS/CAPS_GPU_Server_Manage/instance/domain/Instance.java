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
 * 인스턴스. 사용자가 티어와 이미지를 골라 만든 실행 환경 하나다.
 * 티어의 가용 크기·요율·디스크 할당량과 이미지의 주소는 만들 때 복사해 둔다. 티어나 이미지를 나중에 고쳐도 이미 만든 인스턴스의 값은 바뀌지 않는다.
 * 어느 카드에 놓였는지와 그 카드에 건 설정값은 Runner가 배치를 보고할 때 채워진다. 그 전에는 비어 있다.
 * 행은 지우지 않는다. 끝난 인스턴스도 이력으로 남고, 같은 접속 이름으로 새로 만들면 그 홈 디렉터리가 이어진다.
 * 수정할 때는 바뀐 칸만 쓴다(@DynamicUpdate). 웹 도구 스위치를 고치는 요청이 그사이의 상태 변경을 예전 값으로 되돌리지 않는다.
 */
@Entity
@Table(name = "instance")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Instance {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 소유자 */
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "tier_id", nullable = false, updatable = false)
	private Tier tier;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "image_id", nullable = false, updatable = false)
	private Image image;

	/** 놓인 그래픽카드. Runner가 배치를 보고하기 전에는 비어 있다. 장비는 카드에서 찾는다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "gpu_id")
	private Gpu gpu;

	/** 인스턴스 이름. 비어 있으면 기본 인스턴스다 */
	@Column(length = 20, updatable = false)
	private String name;

	/** 접속 이름. 학번(기본 인스턴스) 또는 학번-이름. 활성 인스턴스끼리는 겹치지 않는다(DB의 부분 유니크 인덱스) */
	@Column(name = "ssh_username", nullable = false, updatable = false, length = 45)
	private String sshUsername;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private InstanceStatus status;

	@Enumerated(EnumType.STRING)
	@Column(name = "end_reason", length = 30)
	private EndReason endReason;

	/** 사유 상세. 시작 실패 원인이나 관리자가 적은 강제 종료 사유 */
	@Column(name = "end_message", length = 500)
	private String endMessage;

	/** 놓인 카드에 건 설정값(가용 크기 + 그 카드 모델의 손실). 배치 전에는 비어 있다 */
	@Column(name = "vram_limit_mib")
	private Integer vramLimitMib;

	/** 놓인 자리의 연산 상한(%). 배치 전이거나 연산 제한을 끈 티어면 비어 있다 */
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

	/** 만들 때 복사해 둔 이미지의 레지스트리 주소. Runner에는 이 값을 넘긴다 */
	@Column(name = "image_reference", nullable = false, updatable = false, length = 255)
	private String imageReference;

	/** 웹 도구 스위치. 주피터는 켜진 채로, 텐서보드는 꺼진 채로 시작한다 */
	@Column(name = "jupyter_enabled", nullable = false)
	private boolean jupyterEnabled;

	@Column(name = "tensorboard_enabled", nullable = false)
	private boolean tensorboardEnabled;

	/** 웹 도구에 들어갈 때 쓰는 토큰. 만들 때 발급해 Runner에 넘긴다 */
	@Column(name = "jupyter_token", updatable = false, length = 64)
	private String jupyterToken;

	/** Runner가 실행 보고와 함께 주는 내부 라우팅 정보(JSON 글) */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "access_info")
	private String accessInfo;

	/** 요청 시각 */
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** 실행을 시작한 시각. 과금의 시작이다 */
	@Column(name = "started_at")
	private Instant startedAt;

	/** 끝난 시각. 과금의 끝이다 */
	@Column(name = "ended_at")
	private Instant endedAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 생성 요청을 접수한 인스턴스. 티어와 이미지에서 사양을 이때 복사한다. name이 null이면 기본 인스턴스다. */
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
		instance.jupyterEnabled = true;
		instance.tensorboardEnabled = false;
		instance.jupyterToken = jupyterToken;
		return instance;
	}

	/** 접속 이름. 기본 인스턴스는 학번, 이름이 있으면 학번-이름이다. */
	public static String sshUsernameOf(String studentNo, String name) {
		return name == null ? studentNo : studentNo + "-" + name;
	}

	/**
	 * 상태를 바꾸고, 그 전이와 함께 적을 것을 적는다. 지금 상태에서 할 수 없는 전이면 아무것도 바꾸지 않고 false를 돌려준다.
	 * 부르는 곳은 InstanceService.transit 하나다. 행을 잠근 뒤에 부른다.
	 */
	public boolean apply(InstanceTransition transition) {
		if (!transition.allowedFrom(status)) {
			return false;
		}
		switch (transition.to()) {
			case PROVISIONING -> {
				InstanceTransition.Placement placement = transition.placement();
				gpu = placement.gpu();
				vramLimitMib = placement.vramLimitMib();
				computeLimitPct = placement.computeLimitPct();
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
				// 끝나는 전이. 종료를 요청해 둔 인스턴스가 꺼진 것이면 요청할 때 적은 사유를 그대로 둔다
				if (!(status == InstanceStatus.STOPPING && transition.to() == InstanceStatus.STOPPED)) {
					endReason = transition.endReason();
				}
				if (transition.endMessage() != null) {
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

	public boolean isOwnedBy(Long userId) {
		return user.getId().equals(userId);
	}

	/**
	 * 이 인스턴스가 쓴 크레딧. 실행 중이면 지금까지, 끝났으면 끝난 시각까지이고(끝날 때의 정산 금액과 같다), 실행된 적이 없으면 0이다.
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
}
