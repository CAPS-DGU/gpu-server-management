package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = """
		티어 추가 요청. 이름은 30자 이하이며 앞뒤 공백은 제거하고 저장한다.
		생략하면 `color`는 `GRAY`, `computeMode`는 `SHARE`, `creditPerHour`는 0, `practice`는 `false`, `enabled`는 `true`로 처리한다.
		`gpuId`를 지정하면 티어를 만들면서 그 카드에 자리를 `slots`개(생략하면 1개) 추가한다.
		`gradeIds`는 이 크기를 둘 수 있는 카드 등급이다. 생략하거나 비우면 어느 카드에나 둘 수 있다.""")
public record CreateTierRequest(
		@NotNull(message = "이름을 입력해 주세요.")
		@Size(max = 30, message = "이름은 30자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		TierColor color,
		@NotNull(message = "가용 크기를 입력해 주세요.")
		@Min(value = 1, message = "가용 크기는 1MiB 이상이어야 합니다.")
		@Max(value = Tier.MAX_USABLE_MIB, message = "가용 크기는 1,048,576MiB 이하여야 합니다.") Integer usableMib,
		ComputeMode computeMode,
		@NotNull(message = "디스크 할당량을 입력해 주세요.")
		@Min(value = 1, message = "디스크 할당량은 1GB 이상이어야 합니다.") Integer diskQuotaGb,
		@DecimalMin(value = "0", message = "요율은 0 이상이어야 합니다.")
		@Digits(integer = 6, fraction = 2, message = "요율은 소수 둘째 자리까지, 999999.99 이하로 입력해 주세요.") BigDecimal creditPerHour,
		Boolean practice,
		Boolean enabled,
		Long gpuId,
		@Min(value = 1, message = "자리 수는 1 이상이어야 합니다.") Integer slots,
		java.util.List<Long> gradeIds) {
}
