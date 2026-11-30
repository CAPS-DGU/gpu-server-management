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
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 비울 수 있는 필드가 없어 null은 "보내지 않음"과 같다. */
@Schema(description = """
		티어 수정 요청. 본문에 넣은 필드만 변경한다.
		카드의 자리 수는 카드 나누기 API(`PUT /api/v1/admin/gpus/{gpuId}/tiers`)로 변경한다.""")
public record UpdateTierRequest(
		@Size(max = 30, message = "이름은 30자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		TierColor color,
		@Min(value = 1, message = "가용 크기는 1MiB 이상이어야 합니다.")
		@Max(value = Tier.MAX_USABLE_MIB, message = "가용 크기는 1,048,576MiB 이하여야 합니다.") Integer usableMib,
		ComputeMode computeMode,
		@Min(value = 1, message = "디스크 할당량은 1GB 이상이어야 합니다.") Integer diskQuotaGb,
		@DecimalMin(value = "0", message = "요율은 0 이상이어야 합니다.")
		@Digits(integer = 6, fraction = 2, message = "요율은 소수 둘째 자리까지, 999999.99 이하로 입력해 주세요.") BigDecimal creditPerHour,
		Boolean practice,
		Boolean enabled,
		@io.swagger.v3.oas.annotations.media.Schema(description = "이 크기를 둘 수 있는 카드 등급. 생략하면 그대로, 빈 배열이면 어느 카드에나. 등급에서 빠진 카드의 빈 자리는 지우고, 사용 중인 자리가 있으면 409다")
		java.util.List<Long> gradeIds) {
}
