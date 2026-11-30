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

	/** 등급. 정하지 않은 모델의 카드에는 등급을 정한 크기를 둘 수 없다 */
	@jakarta.persistence.ManyToOne
	@jakarta.persistence.JoinColumn(name = "grade_id")
	private CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade grade;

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

	public void changeGrade(CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade grade) {
		this.grade = grade;
	}
}
