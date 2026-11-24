package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 금액이 0이거나 부호가 종류에 맞지 않는지는 CreditService가 검사한다(400 INVALID_AMOUNT). */
@Schema(description = """
		크레딧 부여, 조정 요청. `amount`는 사용자 한 명에게 적용할 금액이다(소수 둘째 자리까지, 절댓값 1,000,000 이하).
		`type`은 `GRANT`(부여, 양수만) 또는 `ADJUST`(조정, 음수 가능)이고, `ADJUST`에는 사유(`memo`)가 필요하다.
		`userIds`에는 한 번에 200명까지 지정할 수 있고, 같은 사용자를 여러 번 지정해도 한 번만 적용한다.""")
public record GrantRequest(
		@NotEmpty(message = "대상을 한 명 이상 선택해 주세요.")
		@Size(max = GrantRequest.MAX_USERS, message = "한 번에 200명까지 선택할 수 있습니다.")
		List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") Long> userIds,
		@NotNull(message = "종류를 선택해 주세요.") CreditType type,
		@NotNull(message = "금액을 입력해 주세요.")
		@Digits(integer = 7, fraction = 2, message = "금액은 소수 둘째 자리까지 입력해 주세요.")
		@DecimalMin(value = "-" + GrantRequest.MAX_AMOUNT, message = GrantRequest.AMOUNT_RANGE)
		@DecimalMax(value = GrantRequest.MAX_AMOUNT, message = GrantRequest.AMOUNT_RANGE) BigDecimal amount,
		@Size(max = 200, message = "사유는 200자까지 입력할 수 있습니다.") String memo) {

	/** 한 번에 지정할 수 있는 서로 다른 사용자 수 */
	static final int MAX_USERS = 200;

	/** 한 명에게 한 번에 적용할 수 있는 금액의 절댓값 */
	static final String MAX_AMOUNT = "1000000";
	static final String AMOUNT_RANGE = "금액은 -1,000,000에서 1,000,000 사이로 입력해 주세요.";

	/** 같은 id를 여러 번 지정해도 하나로 본다. 대상 수의 상한도 그 뒤에 적용한다 */
	public GrantRequest {
		userIds = userIds == null ? null : userIds.stream().distinct().toList();
	}
}
