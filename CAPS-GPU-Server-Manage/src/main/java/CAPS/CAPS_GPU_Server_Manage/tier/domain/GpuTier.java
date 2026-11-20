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
 * 그래픽카드에 둔 티어의 자리. 한 줄이 "이 카드에 이 티어의 자리 몇 개"다.
 * 정한 개수가 곧 사용자에게 열리는 자리다. 카드가 지워지면 DB가 함께 지운다(ON DELETE CASCADE).
 */
@Entity
@Table(name = "gpu_tier")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GpuTier {

	@EmbeddedId
	private GpuTierId id;

	/** 자리 수. 1 이상이다. 자리가 없는 줄은 두지 않고 지운다 */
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
