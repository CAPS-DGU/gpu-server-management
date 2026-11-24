package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		한 티어의 자리를 지정한 카드를 모델별로 묶은 것. `gpuCount`는 이 모델의 카드 중 이 티어의 자리가 있는 카드 수, `slots`는 그 카드들에 지정한 자리 수의 합계다.
		`sharePct`는 자리 하나가 카드 한 장에서 차지하는 비율이다(풀이 가장 작은 카드 기준).""")
public record TierGpuShare(String gpuModel, int gpuCount, BigDecimal sharePct, int slots) {
}
