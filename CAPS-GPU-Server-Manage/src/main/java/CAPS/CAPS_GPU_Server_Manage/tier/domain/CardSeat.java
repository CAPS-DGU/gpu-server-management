package CAPS.CAPS_GPU_Server_Manage.tier.domain;

/**
 * 카드에 둔 한 티어의 자리를 읽은 한 줄(gpu_tier와 tier). 자리 계산의 입력이다.
 * used는 그 카드에 놓인 그 티어의 활성 인스턴스 수다.
 */
public record CardSeat(Long gpuId, Long tierId, String tierName, TierColor color, int usableMib, boolean tierEnabled,
		int slots, int used) {
}
