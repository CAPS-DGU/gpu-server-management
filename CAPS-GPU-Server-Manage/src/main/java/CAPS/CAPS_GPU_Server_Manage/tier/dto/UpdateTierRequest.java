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
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * PATCH /admin/tiers/{tierId} 요청. 보낸 필드만 바꾼다. 비울 수 있는 필드가 없어 null은 "보내지 않음"과 같다.
 * 카드에 자리를 두거나 빼는 것은 PUT /admin/gpus/{gpuId}/tiers로 한다(이 요청에는 gpuId 필드가 없다).
 */
public record UpdateTierRequest(
		@Size(max = 30, message = "이름은 30자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		TierColor color,
		@Min(value = 1, message = "가용 크기는 1MiB 이상이어야 합니다.")
		@Max(value = Tier.MAX_USABLE_MIB, message = "가용 크기가 너무 큽니다.") Integer usableMib,
		ComputeMode computeMode,
		@Min(value = 1, message = "디스크 할당량은 1GB 이상이어야 합니다.") Integer diskQuotaGb,
		@DecimalMin(value = "0", message = "요율은 0 이상이어야 합니다.")
		@Digits(integer = 6, fraction = 2, message = "요율은 소수 둘째 자리까지, 999999.99 이하로 입력해 주세요.") BigDecimal creditPerHour,
		Boolean practice,
		Boolean enabled) {
}
