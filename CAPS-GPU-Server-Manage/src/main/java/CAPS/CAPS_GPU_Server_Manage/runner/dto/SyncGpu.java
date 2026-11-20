package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

/**
 * 동기화 응답 안의 그래픽카드 하나. index는 장비 안의 카드 번호다.
 * tiers는 그 카드를 나눈 결과이고, 빈 배열이면 자리가 없는 카드라 배치하지 않는다.
 */
public record SyncGpu(int index, List<TierSlots> tiers) {

	/** 그 카드에 둔 한 티어의 자리 수 */
	public record TierSlots(Long tierId, int slots) {
	}
}
