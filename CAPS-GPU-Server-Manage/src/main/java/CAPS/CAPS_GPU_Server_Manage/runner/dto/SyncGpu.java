package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		동기화 응답의 그래픽카드. `index`는 장비 안의 카드 번호이고 `uuid`는 NVML GPU UUID다(측정 전에 받은 카드는 없을 수 있다).
		`tiers`는 카드에 지정한 티어별 자리 수이며, 빈 배열이면 인스턴스를 배치하지 않는 카드다.
		`unavailableReason`은 Runner가 하트비트로 알린, 지금 배치에 쓸 수 없는 이유다. 쓸 수 있는 카드에는 없다.""")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SyncGpu(int index, String uuid, List<TierSlots> tiers, String unavailableReason) {

	/** 카드에 둔 한 티어의 자리 수와 그중 활성 인스턴스가 쓰고 있는 수 */
	@Schema(name = "SyncTierSlots")
	public record TierSlots(Long tierId, int slots, int used) {
	}
}
