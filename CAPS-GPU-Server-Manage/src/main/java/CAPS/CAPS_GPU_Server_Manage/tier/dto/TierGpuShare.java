package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

/**
 * 한 티어의 자리를 둔 그래픽카드를 모델별로 묶은 것. gpuCount는 해당 모델의 카드 중 이 티어의 자리가 있는 카드 수,
 * slots는 이 카드들에 지정한 자리 수의 합계, sharePct는 자리 하나가 카드 한 장에서 차지하는 비율이다(풀이 가장 작은 카드 기준).
 */
public record TierGpuShare(String gpuModel, int gpuCount, BigDecimal sharePct, int slots) {
}
