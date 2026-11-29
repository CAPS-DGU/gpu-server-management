package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 그래픽카드에 지정한 티어의 자리. 행 하나가 "이 카드에 이 티어의 자리 몇 개"를 나타낸다.
 * 지정한 개수가 곧 사용자에게 열리는 자리다. 카드가 삭제되면 DB가 함께 삭제한다(ON DELETE CASCADE).
 */
@Entity
@Table(name = "gpu_tier")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GpuTier {

	@EmbeddedId
	private GpuTierId id;

	/** 자리 수. 1 이상이다. 자리가 없는 행은 남기지 않고 삭제한다 */
	@Column(nullable = false)
	private int slots;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	public static GpuTier of(Long gpuId, Long tierId, int slots) {
		GpuTier gpuTier = new GpuTier();
		gpuTier.id = new GpuTierId(gpuId, tierId);
		gpuTier.slots = slots;
		return gpuTier;
	}

	public Long getTierId() {
		return id.getTierId();
	}

	public void changeSlots(int slots) {
		this.slots = slots;
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
