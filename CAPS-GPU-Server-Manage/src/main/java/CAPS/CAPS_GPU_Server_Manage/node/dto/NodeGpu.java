package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.SlotMath;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		장비 응답에 포함되는 그래픽카드. `poolMib`는 나눠 줄 수 있는 총량이고, `lossMib`(손실)와 `marginMib`(여유분)는 카드 모델마다 측정으로 정한 값이다.
		`allocatedMib`는 카드를 쓰고 있는 활성 인스턴스가 차지하는 양(통째로 쓰는 인스턴스는 풀 전체), `freeMib`는 남은 양이다.
		`uuid`는 NVML GPU UUID, `unavailableReason`은 Runner가 알린 배치 불가 사유이며 쓸 수 있는 카드는 `null`이다.
		카드 모델의 `grade`는 인스턴스 티어이며 없으면 이 카드에는 인스턴스를 놓지 않는다.""")
public record NodeGpu(Long id, int deviceIndex, String uuid, GpuModelRef model, int poolMib, int lossMib,
		int marginMib, long allocatedMib, BigDecimal allocatedPct, long freeMib, int instances, String unavailableReason) {

	public static NodeGpu from(CardUse card) {
		return new NodeGpu(card.gpu().getId(), card.gpu().getDeviceIndex(), card.gpu().getUuid(),
				GpuModelRef.from(card.gpu().getModel()), card.poolMib(), card.gpu().getModel().getLossMib(),
				card.gpu().getModel().getMarginMib(), card.usedMib(), SlotMath.pct(card.usedMib(), card.poolMib()),
				card.freeMib(), card.occupants().size(), card.gpu().getUnavailableReason());
	}
}
