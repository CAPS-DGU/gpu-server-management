package CAPS.CAPS_GPU_Server_Manage.credit.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;

/**
 * 크레딧 계산. 상태가 없어 어디서나 호출할 수 있다. 공식은 여기 한 곳에만 둔다.
 * 금액은 소수 둘째 자리까지, 남은 시간은 소수 첫째 자리까지 반올림한다.
 */
public final class CreditMath {

	private static final BigDecimal SECONDS_PER_HOUR = BigDecimal.valueOf(3600);
	private static final int AMOUNT_SCALE = 2;
	private static final int HOURS_SCALE = 1;
	private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(AMOUNT_SCALE);

	private CreditMath() {
	}

	/**
	 * 과금 중인 인스턴스 하나: 만들 때 복사해 둔 요율과 실행을 시작한 시각.
	 * 과금 중이란 실행을 시작했고(started_at) 아직 끝나지 않은(ended_at 없음) 것이다. 실행 중인 것과, 실행 중에 종료가 요청된 것이 포함된다.
	 */
	public record Charging(BigDecimal creditPerHour, Instant startedAt, Long nodeId) {

		public Charging(BigDecimal creditPerHour, Instant startedAt) {
			this(creditPerHour, startedAt, null);
		}
	}

	/** 과금하지 않는 시간(초): 장비의 보고가 끊겨 사용자가 서버를 쓸 수 없던 시간이다(OutageService.unbilledSeconds) */
	@FunctionalInterface
	public interface Unbilled {

		Unbilled NONE = (nodeId, from, to) -> 0;

		long seconds(Long nodeId, Instant from, Instant to);

		/** 지금 과금이 멈춰 있는지(보고가 끊긴 장비) */
		default boolean pausedAt(Long nodeId, Instant now) {
			return seconds(nodeId, now.minusSeconds(1), now) > 0;
		}
	}

	/**
	 * 사용분: 요율 × (끝 − 시작)의 초 ÷ 3600.
	 * 실행된 적이 없으면(시작이 없으면) 0이고, 끝이 시작보다 앞이어도 0이다.
	 */
	public static BigDecimal usage(BigDecimal creditPerHour, Instant startedAt, Instant until) {
		return usage(creditPerHour, startedAt, until, 0);
	}

	/** 사용분에서 과금하지 않는 시간(unbilledSeconds, 보고가 끊긴 시간)을 뺀다 */
	public static BigDecimal usage(BigDecimal creditPerHour, Instant startedAt, Instant until, long unbilledSeconds) {
		if (startedAt == null) {
			return ZERO;
		}
		long seconds = Math.max(Duration.between(startedAt, until).getSeconds() - Math.max(unbilledSeconds, 0), 0);
		return creditPerHour.multiply(BigDecimal.valueOf(seconds))
				.divide(SECONDS_PER_HOUR, AMOUNT_SCALE, RoundingMode.HALF_UP);
	}

	/** 과금 중인 인스턴스가 지금까지 사용한 크레딧의 합. 인스턴스마다 정산할 때와 같은 식으로 구해 더한다 */
	public static BigDecimal accrued(Collection<Charging> charging, Instant now) {
		return accrued(charging, now, Unbilled.NONE);
	}

	/** 과금 중인 인스턴스가 지금까지 사용한 크레딧의 합. 보고가 끊긴 시간은 빼고, 정산과 같은 식으로 구한다 */
	public static BigDecimal accrued(Collection<Charging> charging, Instant now, Unbilled unbilled) {
		return charging.stream()
				.map(one -> usage(one.creditPerHour(), one.startedAt(), now,
						unbilled.seconds(one.nodeId(), one.startedAt(), now)))
				.reduce(ZERO, BigDecimal::add);
	}

	/**
	 * 추정 잔액: 정산된 잔액 − 과금 중인 인스턴스의 사용분 합. 0 아래로 내려가지 않는다.
	 * 정산도 남은 잔액까지만 차감하므로(CreditService.settle), 사용분이 잔액을 넘으면 추정 잔액은 0이다
	 */
	public static BigDecimal estimatedBalance(BigDecimal settledBalance, BigDecimal accrued) {
		return settledBalance.subtract(accrued).max(ZERO).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
	}

	/** 감소 속도: 과금 중인 인스턴스의 시간당 요율 합. 과금 중인 것이 없으면 0이다 */
	public static BigDecimal burnRate(Collection<Charging> charging) {
		return burnRate(charging, null, Unbilled.NONE);
	}

	/** 감소 속도. 지금 보고가 끊겨 과금이 멈춘 인스턴스는 빼고 더한다 */
	public static BigDecimal burnRate(Collection<Charging> charging, Instant now, Unbilled unbilled) {
		return charging.stream()
				.filter(one -> now == null || !unbilled.pausedAt(one.nodeId(), now))
				.map(Charging::creditPerHour)
				.reduce(ZERO, BigDecimal::add)
				.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
	}

	/** 남은 시간: 추정 잔액 ÷ 감소 속도. 감소 속도가 0이면 줄어들지 않으므로 null이다 */
	public static BigDecimal hoursLeft(BigDecimal balance, BigDecimal burnRatePerHour) {
		if (burnRatePerHour.signum() == 0) {
			return null;
		}
		return balance.divide(burnRatePerHour, HOURS_SCALE, RoundingMode.HALF_UP);
	}
}
