package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * PUT /admin/gpus/{gpuId}/tiers 요청. 본문 내용으로 카드의 자리 구성 전체를 덮어쓴다.
 * 목록에 없는 티어는 카드에서 빠지고, 빈 배열이면 자리가 없는 카드가 된다.
 */
public record PutGpuTiersRequest(
		@NotNull(message = "티어 목록을 보내 주세요.")
		List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") @Valid TierSlots> tiers) {

	/** 한 티어의 자리 수 */
	public record TierSlots(
			@NotNull(message = "티어를 선택해 주세요.") Long tierId,
			@NotNull(message = "자리 수를 입력해 주세요.")
			@Min(value = 1, message = "자리 수는 1 이상이어야 합니다.") Integer slots) {
	}
}
