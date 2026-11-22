package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;

/**
 * 그래픽카드 응답에 포함되는, 카드에 둔 한 티어의 자리(API 명세서 7.3).
 * needMib와 sharePct는 자리 하나의 필요량과 비율, computeLimitPct는 자리에 적용되는 연산 상한(%),
 * computeBonusSlots는 그보다 1%를 더 받는 자리 수다. 연산 상한은 저장하지 않고 응답을 만들 때 계산한다.
 */
public record GpuCardTier(Long id, String name, TierColor color, int slots, int used, int needMib, BigDecimal sharePct,
		int computeLimitPct, int computeBonusSlots) {

	public static GpuCardTier from(CardPlan.Line line) {
		return new GpuCardTier(line.tierId(), line.seat().tierName(), line.seat().color(), line.slots(), line.used(),
				line.needMib(), line.sharePct(), line.computeLimitPct(), line.computeBonusSlots());
	}
}
