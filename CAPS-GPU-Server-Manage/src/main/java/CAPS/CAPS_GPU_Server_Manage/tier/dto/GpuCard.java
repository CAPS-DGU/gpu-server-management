package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.node.dto.CardSnapshot;
import CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeRef;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		그래픽카드 한 장. 비율(%) 필드는 모두 이 카드의 풀(`poolMib`, 나눠 줄 수 있는 총량)을 100%로 계산한 값이다.
		`plannedMib`는 지정한 자리 전체의 필요량 합계, `unplannedMib`는 자리로 지정하지 않고 남은 양, `allocatedMib`는 카드에 배치된 활성 인스턴스가 사용 중인 양의 합계다.
		`tiers`가 빈 배열이면 자리를 지정하지 않은 카드다. `slices`는 이 카드에 배치된 활성 인스턴스다.""")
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
