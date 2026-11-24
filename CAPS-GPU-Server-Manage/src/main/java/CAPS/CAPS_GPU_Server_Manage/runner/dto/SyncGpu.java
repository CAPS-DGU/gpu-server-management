package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		동기화 응답의 그래픽카드. `index`는 장비 안의 카드 번호다.
		`tiers`는 카드에 지정한 티어별 자리 수이며, 빈 배열이면 인스턴스를 배치하지 않는 카드다.""")
public record SyncGpu(int index, List<TierSlots> tiers) {

	/** 카드에 둔 한 티어의 자리 수 */
	@Schema(name = "SyncTierSlots")
	public record TierSlots(Long tierId, int slots) {
	}
}
