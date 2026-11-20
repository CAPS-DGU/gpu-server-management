package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

/**
 * 카드 한 장에서 본 한 티어(티어 지정 창이 쓴다). slots는 그 카드에 지금 정해 둔 자리 수(없으면 0), used는 그 가운데 사용 중인 수,
 * needMib와 sharePct는 그 카드에서 자리 하나의 필요량과 비율, maxSlots는 그 카드를 이 티어로만 채울 때 들어가는 수다.
 * maxSlots가 0이면 그 카드보다 큰 티어다.
 */
public record TierMatch(int slots, int used, int needMib, BigDecimal sharePct, int maxSlots) {
}
