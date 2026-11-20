package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.math.BigDecimal;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;

/**
 * 장비 응답 안의 그래픽카드(API 명세서 7.2). lossMib·marginMib는 그 카드 모델의 측정 상수다.
 * plannedMib는 정해 둔 자리 전부의 필요량 합, allocatedMib는 그 가운데 지금 사용 중인 몫의 합이다.
 */
public record NodeGpu(Long id, int deviceIndex, GpuModelRef model, int poolMib, int lossMib, int marginMib,
		long plannedMib, BigDecimal plannedPct, long allocatedMib, BigDecimal allocatedPct, List<PlannedTier> tiers) {

	/** 그 카드에 둔 한 티어의 자리. computeBonusSlots개의 자리는 computeLimitPct보다 1%를 더 받는다 */
	public record PlannedTier(Long id, String name, TierColor color, int slots, int used, int computeLimitPct,
			int computeBonusSlots) {

		static PlannedTier from(CardPlan.Line line) {
			return new PlannedTier(line.tierId(), line.seat().tierName(), line.seat().color(), line.slots(), line.used(),
					line.computeLimitPct(), line.computeBonusSlots());
		}
	}

	public static NodeGpu from(CardSnapshot card) {
		return new NodeGpu(card.gpu().getId(), card.gpu().getDeviceIndex(), GpuModelRef.from(card.gpu().getModel()),
				card.gpu().getPoolMib(), card.gpu().getModel().getLossMib(), card.gpu().getModel().getMarginMib(),
				card.plan().plannedMib(), card.plan().plannedPct(), card.allocatedMib(), card.allocatedPct(),
				card.plan().lines().stream().map(PlannedTier::from).toList());
	}
}
