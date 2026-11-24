package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		카드에 지정한 한 티어의 자리. `slots`는 자리 수, `used`는 그중 사용 중인 수다.
		`needMib`와 `sharePct`는 자리 하나의 필요량과 풀 대비 비율이다.
		`computeLimitPct`는 자리에 적용되는 연산 상한(%)이고, `computeBonusSlots`는 그보다 1%를 더 받는 자리 수다. 연산 상한은 입력하는 값이 아니라 카드를 나눈 결과로 계산한 값이다.""")
public record GpuCardTier(Long id, String name, TierColor color, int slots, int used, int needMib, BigDecimal sharePct,
		int computeLimitPct, int computeBonusSlots) {

	public static GpuCardTier from(CardPlan.Line line) {
		return new GpuCardTier(line.tierId(), line.seat().tierName(), line.seat().color(), line.slots(), line.used(),
				line.needMib(), line.sharePct(), line.computeLimitPct(), line.computeBonusSlots());
	}
}
