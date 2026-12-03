package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;

/** 상단 메뉴의 크레딧 영역과 내 인스턴스 화면에서 사용한다. */
@Schema(description = """
		내 크레딧. `balance`는 추정 잔액(정산된 잔액에서 과금 중인 인스턴스의 지금까지 사용분을 뺀 값), `settledBalance`는 정산된 잔액이다. 둘 다 0 아래로 내려가지 않는다.
		`burnRatePerHour`는 과금 중인 인스턴스의 시간당 요율 합계이고, `hoursLeft`는 남은 시간이다(`burnRatePerHour`가 0이면 `null`).
		`enforced`가 `true`이면 남은 혜택과 추정 잔액의 합이 0일 때 인스턴스 생성을 거절하고, 실행 중에 0이 되면 플랫폼이 인스턴스를 중지한다.
		`monthlyAllowance`는 이번 달 혜택(수업, 연구과제 등으로 매달 받는 크레딧, 여럿이면 가장 큰 것)이고 없으면 0이다.
		`allowanceLeft`는 그중 남은 양(과금 중인 사용분을 먼저 뺀 추정), `allowanceResetsOn`은 다시 채워지는 날(서울 날짜), `privileges`는 쓸 수 있는 혜택의 이름이다.
		사용분은 남은 혜택에서 먼저 나가고, 모자라면 잔액에서 나간다. `hoursLeft`는 둘을 합해 계산한다.""")
public record CreditSummary(BigDecimal balance, BigDecimal settledBalance, BigDecimal burnRatePerHour,
		BigDecimal hoursLeft, boolean enforced, BigDecimal monthlyAllowance, BigDecimal allowanceLeft,
		java.time.LocalDate allowanceResetsOn, java.util.List<String> privileges) {
}
