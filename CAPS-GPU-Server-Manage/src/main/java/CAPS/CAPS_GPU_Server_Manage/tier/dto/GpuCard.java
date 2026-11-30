package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeRef;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.SlotMath;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierKind;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		그래픽카드 한 장과 지금 쓰고 있는 양. 비율(%)은 이 카드의 풀(`poolMib`, 나눠 줄 수 있는 총량)을 100%로 계산한 값이다.
		`usedMib`는 활성 인스턴스가 차지하는 양, `freeMib`는 남은 양이고, `leftoverMib`는 남았지만 이 티어의 어떤 나눠 쓰는 선택지도 들어가지 않는 양이다(단편화).
		`accepting`은 지금 새 인스턴스를 받는 카드인지(운영 중이고 온라인인 장비, 쓸 수 있는 카드, 제공 중인 티어)다.
		`slices`는 카드를 쓰고 있는 활성 인스턴스, `options`는 이 카드의 티어의 선택지마다 지금 이 카드에 더 놓을 수 있는 수다.""")
public record GpuCard(Long id, NodeRef node, int deviceIndex, GpuModelRef model, int poolMib, long usedMib,
		BigDecimal usedPct, long freeMib, long leftoverMib, boolean accepting, String unavailableReason,
		List<GpuSlice> slices, List<OptionRoom> options) {

	@Schema(description = "이 카드에 놓을 수 있는 선택지 하나. `room`은 지금 이 카드에 더 놓을 수 있는 수다(카드 여러 장 선택지는 이 카드가 그중 한 장이 될 수 있는지).")
	public record OptionRoom(Long id, String name, TierColor color, TierKind kind, int cardCount, int room) {
	}

	public static GpuCard of(CardUse card, NodeRef node, long leftoverMib, List<OptionRoom> options) {
		return new GpuCard(card.gpu().getId(), node, card.gpu().getDeviceIndex(), GpuModelRef.from(card.gpu().getModel()),
				card.poolMib(), card.usedMib(), SlotMath.pct(card.usedMib(), card.poolMib()), card.freeMib(), leftoverMib,
				card.accepting(), card.gpu().getUnavailableReason(),
				card.occupants().stream().map(o -> GpuSlice.of(card, o)).toList(), options);
	}
}
