package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		크레딧 부여, 조정 결과. `count`는 적용한 사용자 수, `totalAmount`는 적용한 금액의 합계다.""")
public record GrantResult(int count, BigDecimal totalAmount) {
}
