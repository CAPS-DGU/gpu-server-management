package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 카드 한 장을 티어별 개수로 나눈 결과. 자리별 필요량, 비율, 연산 상한과 카드의 계획량을 함께 담는다.
 * 장비 목록, 그래픽카드 목록, 카드 나누기의 저장 판정, 운영 시작의 판정이 모두 이 계산을 사용한다. 저장하지 않는 값이다.
 */
public record CardPlan(int poolMib, List<Line> lines) {

	/** 가용 크기가 큰 티어가 먼저, 같으면 이름순 */
	private static final Comparator<CardSeat> LARGER_FIRST = Comparator.comparingInt(CardSeat::usableMib).reversed()
			.thenComparing(CardSeat::tierName)
			.thenComparing(CardSeat::tierId);

	/**
	 * 카드에서 본 한 티어의 자리. needMib와 sharePct는 자리 하나의 필요량과 비율이고,
	 * computeLimitPct는 자리에 적용되는 연산 상한, computeBonusSlots는 그보다 1%를 더 받는 자리 수다.
	 */
	public record Line(CardSeat seat, int needMib, BigDecimal sharePct, int computeLimitPct, int computeBonusSlots) {

		public Long tierId() {
			return seat.tierId();
		}

		public int slots() {
			return seat.slots();
		}

		public int used() {
			return seat.used();
		}
	}

	/** lossMib와 marginMib는 카드 모델의 손실과 여유분이다(GpuModel). */
	public static CardPlan of(int poolMib, int lossMib, int marginMib, Collection<CardSeat> seats) {
		List<CardSeat> ordered = seats.stream().sorted(LARGER_FIRST).toList();
		Map<Long, ComputeLimitPlan.Limit> limits = ComputeLimitPlan.of(poolMib, ordered.stream()
				.map(seat -> new ComputeLimitPlan.Bundle(seat.tierId(), seat.tierName(), seat.usableMib(),
						SlotMath.needMib(seat.usableMib(), lossMib, marginMib), seat.slots()))
				.toList());
		List<Line> lines = ordered.stream().map(seat -> {
			int needMib = SlotMath.needMib(seat.usableMib(), lossMib, marginMib);
			ComputeLimitPlan.Limit limit = limits.get(seat.tierId());
			return new Line(seat, needMib, SlotMath.pct(needMib, poolMib), limit.limitPct(), limit.bonusSlots());
		}).toList();
		return new CardPlan(poolMib, lines);
	}

	/** 이 결과의 입력이었던 자리들. 일부를 바꿔 다시 계산할 때 사용한다 */
	public List<CardSeat> seats() {
		return lines.stream().map(Line::seat).toList();
	}

	/** 계획량: 지정한 자리 전체의 필요량 합계 */
	public long plannedMib() {
		return SlotMath.plannedMib(bundles());
	}

	public BigDecimal plannedPct() {
		return SlotMath.pct(plannedMib(), poolMib);
	}

	/** 자리로 지정하지 않고 남은 양. 계획량이 풀을 초과하면(다시 측정해 풀이 줄었을 때) 0이다 */
	public long unplannedMib() {
		return Math.max(poolMib - plannedMib(), 0);
	}

	/** 계획량이 풀을 초과한 양. 초과하지 않으면 0이다 */
	public long overflowMib() {
		return Math.max(plannedMib() - poolMib, 0);
	}

	/** 나눈 결과가 카드에 들어가는지(자리마다 허용치까지는 모자라도 통과시킨다) */
	public boolean fits(int toleranceMib) {
		return SlotMath.fits(poolMib, bundles(), toleranceMib);
	}

	/** 자리를 지정하지 않은 카드인지 */
	public boolean isEmpty() {
		return lines.isEmpty();
	}

	public Optional<Line> lineOf(Long tierId) {
		return lines.stream().filter(line -> line.tierId().equals(tierId)).findFirst();
	}

	private List<SlotMath.Seats> bundles() {
		return lines.stream().map(line -> new SlotMath.Seats(line.needMib(), line.slots())).toList();
	}
}
