package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

@Schema(description = "구성원의 주간 한도. `weeklyLimit`이 `null`이면 제한 없음이다")
public record LabLimitRequest(
		@DecimalMin(value = "0", message = "한도는 0 이상이어야 합니다.")
		@DecimalMax(value = "9999999999.99", message = "한도가 너무 큽니다.")
		@Digits(integer = 10, fraction = 2, message = "한도는 소수 둘째 자리까지 입력할 수 있습니다.") BigDecimal weeklyLimit) {
}
