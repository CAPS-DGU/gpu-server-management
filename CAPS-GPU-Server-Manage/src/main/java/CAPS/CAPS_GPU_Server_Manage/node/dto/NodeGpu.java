package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.math.BigDecimal;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		장비 응답에 포함되는 그래픽카드. `poolMib`는 나눠 줄 수 있는 총량이고, `lossMib`(손실)와 `marginMib`(여유분)는 카드 모델마다 측정으로 정한 값이다.
		`plannedMib`는 지정한 자리 전체의 필요량 합계, `allocatedMib`는 카드에 배치된 활성 인스턴스가 사용 중인 양의 합계다.
		`uuid`는 NVML GPU UUID, `unavailableReason`은 Runner가 알린 배치 불가 사유이며 쓸 수 있는 카드는 `null`이다.""")
public record NodeGpu(Long id, int deviceIndex, String uuid, GpuModelRef model, int poolMib, int lossMib,
		int marginMib, long plannedMib, BigDecimal plannedPct, long allocatedMib, BigDecimal allocatedPct,
		String unavailableReason, List<PlannedTier> tiers) {

	@Schema(description = """
			카드에 지정한 한 티어의 자리. `computeLimitPct`는 자리에 적용되는 연산 상한(%)이고, `computeBonusSlots`개의 자리는 그보다 1%를 더 받는다.""")
	public record PlannedTier(Long id, String name, TierColor color, int slots, int used, int computeLimitPct,
			int computeBonusSlots) {

		static PlannedTier from(CardPlan.Line line) {
			return new PlannedTier(line.tierId(), line.seat().tierName(), line.seat().color(), line.slots(), line.used(),
					line.computeLimitPct(), line.computeBonusSlots());
		}
	}

	public static NodeGpu from(CardSnapshot card) {
		return new NodeGpu(card.gpu().getId(), card.gpu().getDeviceIndex(), card.gpu().getUuid(),
				GpuModelRef.from(card.gpu().getModel()), card.gpu().getPoolMib(), card.gpu().getModel().getLossMib(),
				card.gpu().getModel().getMarginMib(), card.plan().plannedMib(), card.plan().plannedPct(),
				card.allocatedMib(), card.allocatedPct(), card.gpu().getUnavailableReason(),
				card.plan().lines().stream().map(PlannedTier::from).toList());
	}
}
