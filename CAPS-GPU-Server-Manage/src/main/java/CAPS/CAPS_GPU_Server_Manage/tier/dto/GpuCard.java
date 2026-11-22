package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.node.dto.CardSnapshot;
import CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeRef;

/**
 * 그래픽카드 화면의 카드 한 장(API 명세서 7.3). 카드 한 장이 100%다.
 * plannedMib는 지정한 자리 전체의 필요량 합계, unplannedMib는 자리로 지정하지 않고 남은 양,
 * allocatedMib는 현재 사용 중인 몫의 합계다. tiers가 빈 배열이면 자리를 지정하지 않은 카드다.
 */
public record GpuCard(Long id, NodeRef node, int deviceIndex, GpuModelRef model, int poolMib, long plannedMib,
		BigDecimal plannedPct, long unplannedMib, long allocatedMib, BigDecimal allocatedPct, List<GpuCardTier> tiers,
		List<GpuSlice> slices) {

	public static GpuCard of(CardSnapshot card, List<GpuSlice> slices) {
		return new GpuCard(card.gpu().getId(), card.node(), card.gpu().getDeviceIndex(),
				GpuModelRef.from(card.gpu().getModel()), card.gpu().getPoolMib(), card.plan().plannedMib(),
				card.plan().plannedPct(), card.plan().unplannedMib(), card.allocatedMib(), card.allocatedPct(),
				card.plan().lines().stream().map(GpuCardTier::from).toList(), slices);
	}
}
