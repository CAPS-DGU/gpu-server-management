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
 * 그래픽카드 모델. 측정 상수(손실, 여유분)의 단위다. 같은 모델의 카드는 이 값을 함께 쓴다.
 * 행은 측정 보고가 만든다(Runner 연동 단계).
 */
@Entity
@Table(name = "gpu_model")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GpuModel {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 예: RTX 4080 SUPER. 모델끼리 겹치지 않는다 */
	@Column(nullable = false, unique = true, length = 50)
	private String name;

	/** 총 VRAM */
	@Column(name = "vram_mib", nullable = false)
	private int vramMib;

	/** 손실. 티어의 가용 크기에 이 값을 더한 것이 그 카드에 거는 설정값이다 */
	@Column(name = "loss_mib", nullable = false)
	private int lossMib;

	/** 배정 여유분 */
	@Column(name = "margin_mib", nullable = false)
	private int marginMib;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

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
