package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;

/**
 * 카드를 티어별 개수로 나눌 때 사용하는 계산. 상태가 없어 어디서나 호출할 수 있다.
 * 들어가는지는 모두 MiB로 판정하고, %는 화면에 표시하는 값이다(소수 첫째 자리까지 반올림).
 */
public final class SlotMath {

	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	private SlotMath() {
	}

	/** 카드에 들어가는지 계산할 때의 입력. 한 티어의 자리 묶음이다(자리 하나의 필요량과 자리 수) */
	public record Seats(int needMib, int slots) {
	}

	/** 필요량. 자리 하나가 카드에서 차지하는 양이다: 가용 크기 + 카드 모델의 손실 + 여유분 */
	public static int needMib(int usableMib, int lossMib, int marginMib) {
		return usableMib + lossMib + marginMib;
	}

	/** 풀 대비 비율(%) */
	public static BigDecimal pct(long mib, int poolMib) {
		if (poolMib <= 0) {
			return BigDecimal.ZERO.setScale(1);
		}
		return BigDecimal.valueOf(mib).multiply(HUNDRED).divide(BigDecimal.valueOf(poolMib), 1, RoundingMode.HALF_UP);
	}

	/** 계획량: 자리 수 × 필요량의 합계 */
	public static long plannedMib(Collection<Seats> plan) {
		return plan.stream().mapToLong(seats -> (long) seats.slots() * seats.needMib()).sum();
	}

	/**
	 * 나눈 결과가 카드에 들어가는지. 자리 수 × (필요량 − 허용치)의 합계가 풀을 초과하지 않으면 된다.
	 * 자리마다 허용치(기본 1MiB)까지는 모자라도 통과시킨다. 공간이 남는 것은 허용한다.
	 */
	public static boolean fits(int poolMib, Collection<Seats> plan, int toleranceMib) {
		long required = plan.stream()
				.mapToLong(seats -> (long) seats.slots() * Math.max(seats.needMib() - toleranceMib, 0))
				.sum();
		return required <= poolMib;
	}

	/** 카드를 이 티어로만 채울 때 들어가는 자리 수. 0이면 카드보다 큰 티어다 */
	public static int maxSlots(int poolMib, int needMib, int toleranceMib) {
		return Math.max(poolMib, 0) / Math.max(needMib - toleranceMib, 1);
	}

	/** 장비에 있는 한 티어의 전체 자리: 카드에 지정한 자리의 합계. 장비의 동시 인스턴스 상한을 넘지 않는다 */
	public static int nodeTotal(long slots, Integer maxInstances) {
		return (int) cap(slots, maxInstances);
	}

	/**
	 * 장비에 있는 한 티어의 빈 자리: 카드별 (자리 − 사용 중)의 합계.
	 * 장비에서 더 실행할 수 있는 수(동시 인스턴스 상한 − 활성 인스턴스 수)를 넘지 않는다.
	 */
	public static int nodeAvailable(long freeSlots, Integer maxInstances, long activeInstances) {
		long room = maxInstances == null ? freeSlots : Math.max(maxInstances - activeInstances, 0);
		return (int) Math.max(Math.min(freeSlots, room), 0);
	}

	/** 상한이 정해지지 않은 장비(maxInstances가 null)는 자르지 않는다 */
	private static long cap(long value, Integer maxInstances) {
		return maxInstances == null ? value : Math.min(value, Math.max(maxInstances, 0));
	}
}
