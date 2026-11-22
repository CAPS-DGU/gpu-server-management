package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;

/**
 * 관리자 API의 티어 응답(API 명세서 7.4). gpus는 이 티어의 자리를 둔 카드를 모델별로 묶은 것이고,
 * match는 목록을 조회할 때 gpuId를 지정한 경우에만 포함한다.
 */
public record AdminTierResponse(Long id, String name, TierColor color, int usableMib, ComputeMode computeMode,
		int diskQuotaGb, BigDecimal creditPerHour, boolean practice, boolean enabled, long activeInstances,
		List<TierGpuShare> gpus, @JsonInclude(JsonInclude.Include.NON_NULL) TierMatch match) {

	public static AdminTierResponse of(Tier tier, long activeInstances, List<TierGpuShare> gpus, TierMatch match) {
		return new AdminTierResponse(tier.getId(), tier.getName(), tier.getColor(), tier.getUsableMib(),
				tier.getComputeMode(), tier.getDiskQuotaGb(), tier.getCreditPerHour(), tier.isPractice(),
				tier.isEnabled(), activeInstances, gpus, match);
	}
}
