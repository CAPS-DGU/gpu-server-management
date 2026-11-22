package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * POST /admin/tiers 요청. 이름 앞뒤 공백은 제거하고 저장한다.
 * 보내지 않으면 color는 GRAY, computeMode는 SHARE, creditPerHour는 0, practice는 false, enabled는 true로 본다.
 * gpuId를 지정하면 티어를 만들면서 해당 카드에 slots개(보내지 않으면 1)의 자리를 추가한다. 들어가지 않으면 티어도 만들지 않는다.
 */
public record CreateTierRequest(
		@NotNull(message = "이름을 입력해 주세요.")
		@Size(max = 30, message = "이름은 30자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		TierColor color,
		@NotNull(message = "가용 크기를 입력해 주세요.")
		@Min(value = 1, message = "가용 크기는 1MiB 이상이어야 합니다.")
		@Max(value = Tier.MAX_USABLE_MIB, message = "가용 크기가 너무 큽니다.") Integer usableMib,
		ComputeMode computeMode,
		@NotNull(message = "디스크 할당량을 입력해 주세요.")
		@Min(value = 1, message = "디스크 할당량은 1GB 이상이어야 합니다.") Integer diskQuotaGb,
		@DecimalMin(value = "0", message = "요율은 0 이상이어야 합니다.")
		@Digits(integer = 6, fraction = 2, message = "요율은 소수 둘째 자리까지, 999999.99 이하로 입력해 주세요.") BigDecimal creditPerHour,
		Boolean practice,
		Boolean enabled,
		Long gpuId,
		@Min(value = 1, message = "자리 수는 1 이상이어야 합니다.") Integer slots) {
}
