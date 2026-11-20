package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;

/**
 * 생성 화면에 보이는 티어(API 명세서 5.1). 사용자는 어느 그래픽카드에 놓이는지 모르는 채로 고르므로
 * 카드 모델, 카드에서 차지하는 비율, 연산 상한은 담지 않는다.
 * totalSlots와 availableSlots는 지금 온라인이고 운영 중인 장비에 이 티어로 정해 둔 자리와 그 가운데 빈 자리다.
 */
public record TierCard(Long id, String name, TierColor color, int usableMib, int diskQuotaGb, BigDecimal creditPerHour,
		boolean practice, int totalSlots, int availableSlots) {

	public static TierCard of(Tier tier, int totalSlots, int availableSlots) {
		return new TierCard(tier.getId(), tier.getName(), tier.getColor(), tier.getUsableMib(), tier.getDiskQuotaGb(),
				tier.getCreditPerHour(), tier.isPractice(), totalSlots, availableSlots);
	}
}
