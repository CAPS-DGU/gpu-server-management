package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;

/** 상단 메뉴의 크레딧 영역과 내 인스턴스 화면에서 사용한다. */
@Schema(description = """
		내 크레딧. `balance`는 추정 잔액(정산된 잔액에서 과금 중인 인스턴스의 지금까지 사용분을 뺀 값), `settledBalance`는 정산된 잔액이다.
		`burnRatePerHour`는 과금 중인 인스턴스의 시간당 요율 합계이고, `hoursLeft`는 남은 시간이다(`burnRatePerHour`가 0이면 `null`).
		`enforced`가 `true`이면 추정 잔액이 0 이하일 때 인스턴스 생성을 거절한다.""")
public record CreditSummary(BigDecimal balance, BigDecimal settledBalance, BigDecimal burnRatePerHour,
		BigDecimal hoursLeft, boolean enforced) {
}
