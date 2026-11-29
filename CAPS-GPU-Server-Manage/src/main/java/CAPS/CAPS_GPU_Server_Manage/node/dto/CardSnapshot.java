package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.math.BigDecimal;
import java.util.Collection;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardSeat;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.SlotMath;

/**
 * 카드 한 장을 조회한 결과: 카드(장비와 모델 포함), 카드를 나눈 결과, 현재 사용 중인 양의 합계.
 * 응답으로 반환하지 않고 Service 사이에서 주고받는다. 장비 응답과 그래픽카드 응답을 모두 이 값으로 만든다.
 */
public record CardSnapshot(Gpu gpu, NodeRef node, CardPlan plan, long allocatedMib) {

	public static CardSnapshot of(Gpu gpu, boolean nodeOnline, Collection<CardSeat> seats, long allocatedMib) {
		return new CardSnapshot(gpu, NodeRef.of(gpu.getNode(), nodeOnline), planOf(gpu, seats), allocatedMib);
	}

	/** 이 카드를 주어진 자리로 나눴을 때의 결과. 저장하기 전에 들어가는지 확인할 때 사용한다 */
	public CardPlan planWith(Collection<CardSeat> seats) {
		return planOf(gpu, seats);
	}

	/** 사용 중인 양의 비율(%). 100을 넘으면 100.0으로 자른다 */
	public BigDecimal allocatedPct() {
		return SlotMath.pct(Math.min(allocatedMib, gpu.getPoolMib()), gpu.getPoolMib());
	}

	/** 오류 메시지에 표시하는 카드 이름. 예: gpu-a6000 GPU 1 */
	public String label() {
		return node.name() + " GPU " + gpu.getDeviceIndex();
	}

	private static CardPlan planOf(Gpu gpu, Collection<CardSeat> seats) {
		return CardPlan.of(gpu.getPoolMib(), gpu.getModel().getLossMib(), gpu.getModel().getMarginMib(), seats);
	}
}
