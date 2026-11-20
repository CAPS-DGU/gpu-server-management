package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** gpu_tier의 키. 같은 카드에 같은 티어의 줄은 하나다. */
@Embeddable
@Getter
@EqualsAndHashCode
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GpuTierId implements Serializable {

	@Column(name = "gpu_id", nullable = false)
	private Long gpuId;

	@Column(name = "tier_id", nullable = false)
	private Long tierId;
}
