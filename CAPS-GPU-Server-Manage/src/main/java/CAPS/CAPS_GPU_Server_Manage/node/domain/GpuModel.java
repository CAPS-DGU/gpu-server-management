package CAPS.CAPS_GPU_Server_Manage.node.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 그래픽카드 모델. 손실과 여유분은 카드마다 따로 두지 않고 모델마다 하나씩 둔다.
 * 행은 측정 보고가 만든다(RunnerReportService.reportCalibration). 같은 모델의 카드를 다시 측정하면 마지막 값으로 바뀐다.
 */
@Entity
@Table(name = "gpu_model")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GpuModel {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 예: RTX 4080 SUPER. 중복될 수 없다 */
	@Column(nullable = false, unique = true, length = 50)
	private String name;

	/** 총 VRAM */
	@Column(name = "vram_mib", nullable = false)
	private int vramMib;

	/** 손실(MiB). 인스턴스의 GPU 메모리 제한값(vramLimitMib)은 티어의 가용 크기 + 손실이다 */
	@Column(name = "loss_mib", nullable = false)
	private int lossMib;

	/** 여유분(MiB). 자리 하나의 필요량은 가용 크기 + 손실 + 여유분이다(SlotMath.needMib) */
	@Column(name = "margin_mib", nullable = false)
	private int marginMib;

	/** 인스턴스 티어. 없으면 이 모델의 카드에는 인스턴스를 배치하지 않는다 */
	@jakarta.persistence.ManyToOne
	@jakarta.persistence.JoinColumn(name = "grade_id")
	private CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade grade;

	/** 관리자가 직접 티어를 정했는지. 직접 정한 모델은 이름 규칙을 바꿔도 그대로 둔다 */
	@Column(name = "grade_manual", nullable = false)
	private boolean gradeManual;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public static GpuModel of(String name, int vramMib, int lossMib, int marginMib) {
		GpuModel model = new GpuModel();
		model.name = name;
		model.vramMib = vramMib;
		model.lossMib = lossMib;
		model.marginMib = marginMib;
		return model;
	}

	/** 측정한 값으로 바꾼다 */
	public void recalibrate(int vramMib, int lossMib, int marginMib) {
		this.vramMib = vramMib;
		this.lossMib = lossMib;
		this.marginMib = marginMib;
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

	/** 관리자가 직접 정한 티어(null이면 티어 없음) */
	public void assignGrade(CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade grade) {
		this.grade = grade;
		this.gradeManual = true;
	}

	/** 이름 규칙으로 정한 티어. 직접 정한 모델이면 바꾸지 않고 false를 반환한다 */
	public boolean applyRule(CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade grade) {
		if (gradeManual) {
			return false;
		}
		this.grade = grade;
		return true;
	}

	/** 다시 이름 규칙을 따르게 한다(호출한 쪽에서 applyRule로 티어를 정한다) */
	public void followRules() {
		this.gradeManual = false;
	}

	/** 카드에 적힌 메모리(GB): 총 VRAM을 GiB로 반올림한 값. 예: 49140MiB → 48 */
	public int nominalGib() {
		return Math.round(vramMib / 1024f);
	}
}
