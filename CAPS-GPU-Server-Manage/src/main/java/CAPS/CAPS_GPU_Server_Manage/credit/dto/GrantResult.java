package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;

/** POST /admin/credits/grants 응답. count는 적용한 사용자 수, totalAmount는 그들에게 적용한 금액의 합이다. */
public record GrantResult(int count, BigDecimal totalAmount) {
}
