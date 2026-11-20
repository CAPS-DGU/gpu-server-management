package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;

/**
 * 내 크레딧(API 명세서 4.6). 위쪽 메뉴의 크레딧 칸과 내 인스턴스 화면이 쓴다.
 * balance는 지금의 추정 잔액(정산된 잔액 − 과금 중인 인스턴스의 사용분), settledBalance는 정산이 끝난 잔액이다.
 * burnRatePerHour는 과금 중인 인스턴스의 시간당 요율 합이고, 그것이 0이면 hoursLeft는 null이다.
 * enforced는 크레딧 강제 여부(서버 설정)다.
 */
public record CreditSummary(BigDecimal balance, BigDecimal settledBalance, BigDecimal burnRatePerHour,
		BigDecimal hoursLeft, boolean enforced) {
}
