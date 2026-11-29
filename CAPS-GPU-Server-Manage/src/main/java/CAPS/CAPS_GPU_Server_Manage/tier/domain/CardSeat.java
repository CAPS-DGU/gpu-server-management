package CAPS.CAPS_GPU_Server_Manage.tier.domain;

/**
 * 카드에 지정한 한 티어의 자리(gpu_tier와 tier를 조회한 결과의 한 행). 자리 계산의 입력이다.
 * used는 이 카드에 배치된 이 티어의 활성 인스턴스 수다.
 */
public record CardSeat(Long gpuId, Long tierId, String tierName, TierColor color, int usableMib, boolean tierEnabled,
		int slots, int used) {
}
