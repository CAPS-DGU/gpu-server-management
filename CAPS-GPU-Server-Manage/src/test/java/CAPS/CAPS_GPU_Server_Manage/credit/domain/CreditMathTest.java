package CAPS.CAPS_GPU_Server_Manage.credit.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;

/** 크레딧 계산(CreditMath). */
class CreditMathTest {

	private static final Instant NOW = Instant.parse("2026-11-17T05:00:13Z");

	@Test
	@DisplayName("사용분은 요율 × 초 ÷ 3600이고 소수 둘째 자리까지 반올림한다. 3시간 21분 7초에 요율 50이면 167.60이다")
	void usageIsRateTimesSeconds() {
		Instant startedAt = NOW.minusSeconds(3 * 3600 + 21 * 60 + 7);
		assertThat(CreditMath.usage(new BigDecimal("50.00"), startedAt, NOW)).isEqualTo(new BigDecimal("167.60"));

		// 반올림: 요율 8로 1초는 0.0022…라 0.00, 3초는 0.0066…이라 0.01이다
		assertThat(CreditMath.usage(new BigDecimal("8.00"), NOW, NOW.plusSeconds(1))).isEqualTo(new BigDecimal("0.00"));
		assertThat(CreditMath.usage(new BigDecimal("8.00"), NOW, NOW.plusSeconds(3))).isEqualTo(new BigDecimal("0.01"));
		// 실행된 적이 없으면 0이고, 끝이 시작보다 앞이어도 0이다
		assertThat(CreditMath.usage(new BigDecimal("50.00"), null, NOW)).isEqualTo(new BigDecimal("0.00"));
		assertThat(CreditMath.usage(new BigDecimal("50.00"), NOW, NOW.minusSeconds(60))).isEqualTo(new BigDecimal("0.00"));
	}

	@Test
	@DisplayName("추정 잔액은 정산된 잔액에서 과금 중인 인스턴스의 사용분을 뺀 값이다. 1,909.30에서 659.30을 빼면 1,250.00이고 감소 속도 33으로 37.9시간 남는다")
	void estimatesBalanceBurnRateAndHoursLeft() {
		// 요율 25로 24시간(600.00)과 요율 8로 7시간 24분 45초(59.30)
		List<Charging> charging = List.of(
				new Charging(new BigDecimal("25.00"), NOW.minusSeconds(24 * 3600)),
				new Charging(new BigDecimal("8.00"), NOW.minusSeconds(7 * 3600 + 24 * 60 + 45)));

		BigDecimal accrued = CreditMath.accrued(charging, NOW);
		assertThat(accrued).isEqualTo(new BigDecimal("659.30"));
		BigDecimal balance = CreditMath.estimatedBalance(new BigDecimal("1909.30"), accrued);
		assertThat(balance).isEqualTo(new BigDecimal("1250.00"));
		BigDecimal burnRate = CreditMath.burnRate(charging);
		assertThat(burnRate).isEqualTo(new BigDecimal("33.00"));
		assertThat(CreditMath.hoursLeft(balance, burnRate)).isEqualTo(new BigDecimal("37.9"));
	}

	@Test
	@DisplayName("과금 중인 인스턴스가 없으면 추정 잔액은 정산된 잔액 그대로이고, 감소 속도는 0, 남은 시간은 없다")
	void nothingChargingMeansNoHoursLeft() {
		List<Charging> none = List.of();
		BigDecimal balance = CreditMath.estimatedBalance(new BigDecimal("1909.30"), CreditMath.accrued(none, NOW));
		assertThat(balance).isEqualTo(new BigDecimal("1909.30"));
		assertThat(CreditMath.burnRate(none)).isEqualTo(new BigDecimal("0.00"));
		assertThat(CreditMath.hoursLeft(balance, CreditMath.burnRate(none))).isNull();
		// 사용분이 잔액을 넘어도 추정 잔액은 0 아래로 내려가지 않는다
		assertThat(CreditMath.estimatedBalance(new BigDecimal("100.00"), new BigDecimal("150.00"))).isEqualTo(new BigDecimal("0.00"));
		// 요율이 0인 티어의 인스턴스만 실행 중일 때도 줄어들지 않는다
		List<Charging> free = List.of(new Charging(new BigDecimal("0.00"), NOW.minusSeconds(3600)));
		assertThat(CreditMath.hoursLeft(balance, CreditMath.burnRate(free))).isNull();
	}
}
