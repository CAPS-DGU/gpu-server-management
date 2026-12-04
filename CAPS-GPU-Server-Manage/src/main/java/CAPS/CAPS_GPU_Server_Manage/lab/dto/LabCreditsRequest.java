package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

@Schema(description = "연구실의 주 크레딧. 0이면 연구실 크레딧을 쓰지 않는다")
public record LabCreditsRequest(
		@NotNull(message = "주 크레딧을 입력해 주세요.")
		@DecimalMin(value = "0", message = "주 크레딧은 0 이상이어야 합니다.")
		@DecimalMax(value = "9999999999.99", message = "주 크레딧이 너무 큽니다.")
		@Digits(integer = 10, fraction = 2, message = "주 크레딧은 소수 둘째 자리까지 입력할 수 있습니다.") BigDecimal weeklyCredits) {
}
