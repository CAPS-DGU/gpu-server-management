package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierKind;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 VRAM 선택지. `gradeId`는 인스턴스 티어이며 이전 크기는 `null`이다(꺼져 있다).
		`vramGib`, `kind`, `cardCount`는 만든 뒤 바뀌지 않는다. `creditPerHour`는 티어 요율 × VRAM × 카드 수다.
		`runTimeLimitHours`는 실행 시간 제한(시간)이며 제한이 없으면 `null`이다.
		`activeInstances`는 이 선택지의 활성 인스턴스 수, `everUsed`는 인스턴스가 한 번이라도 쓴 선택지인지(쓴 선택지는 지울 수 없다),
		`room`은 지금 더 만들 수 있는 수, `state`와 `hint`는 사용자 화면과 같은 값이다.""")
public record AdminTierResponse(Long id, String name, Long gradeId, TierKind kind, Integer vramGib, int cardCount,
		int usableMib, TierColor color, ComputeMode computeMode, int diskQuotaGb, Integer runTimeLimitHours,
		BigDecimal creditPerHour, boolean practice, boolean enabled, long activeInstances, boolean everUsed, int room, OptionState state,
		CardHint hint) {

	public static AdminTierResponse of(Tier tier, long activeInstances, boolean everUsed, int room, OptionState state,
			CardHint hint) {
		return new AdminTierResponse(tier.getId(), tier.getName(), tier.getGrade() == null ? null : tier.getGrade().getId(),
				tier.getKind(), tier.getVramGib(), tier.getCardCount(), tier.getUsableMib(), tier.getColor(),
				tier.getComputeMode(), tier.getDiskQuotaGb(), tier.getRunTimeLimitHours(), tier.getCreditPerHour(), tier.isPractice(), tier.isEnabled(),
				activeInstances, everUsed, room, state, hint);
	}
}
