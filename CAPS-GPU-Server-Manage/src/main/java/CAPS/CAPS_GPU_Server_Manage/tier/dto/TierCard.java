package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 생성 화면에 표시되는 티어. 이름의 Card는 화면의 카드 UI이고 그래픽카드가 아니다.
 * 크기는 등급으로 카드가 정해지므로 어떤 그래픽카드인지(gpuModels) 보인다(클라우드의 인스턴스 유형처럼). 카드에서 차지하는 비율과 연산 상한은 포함하지 않는다.
 */
@Schema(description = """
		사용자가 선택할 수 있는 티어. `usableMib`는 인스턴스가 사용할 수 있는 GPU 메모리(MiB), `creditPerHour`는 시간당 요율이다.
		`totalSlots`와 `availableSlots`는 온라인이고 운영 중인 장비에 이 티어로 지정한 자리 수와 그중 빈 자리 수다.
		`gpuModels`는 이 크기의 자리가 있는 그래픽카드 모델의 이름이다(예: NVIDIA GeForce RTX 3060).
		`runTimeLimitHours`는 카드를 나눠 쓰는 사양이라 한 번에 실행할 수 있는 시간(시간)이며, 상한이 없으면 `null`이다.""")
public record TierCard(Long id, String name, TierColor color, int usableMib, int diskQuotaGb, BigDecimal creditPerHour,
		boolean practice, int totalSlots, int availableSlots, java.util.List<String> gpuModels, Integer runTimeLimitHours) {

	public static TierCard of(Tier tier, int totalSlots, int availableSlots, java.util.List<String> gpuModels,
			Integer runTimeLimitHours) {
		return new TierCard(tier.getId(), tier.getName(), tier.getColor(), tier.getUsableMib(), tier.getDiskQuotaGb(),
				tier.getCreditPerHour(), tier.isPractice(), totalSlots, availableSlots, gpuModels, runTimeLimitHours);
	}
}
