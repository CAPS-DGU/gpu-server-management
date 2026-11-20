package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 장비 한 대가 한 티어에 내놓은 자리(ERD 5장 "장비의 티어별 자리").
 * total은 그 장비의 카드마다 정한 자리의 합, used는 그 가운데 사용 중인 수, available은 빈 자리다.
 * total과 available은 장비의 동시 인스턴스 상한에 맞춰 자른 값이다.
 */
public record TierSeats(Long tierId, String tierName, TierColor color, int usableMib, boolean tierEnabled, int total,
		int used, int available) {

	/** 가용 크기가 큰 티어가 먼저, 같으면 이름순 */
	private static final Comparator<TierSeats> LARGER_FIRST = Comparator.comparingInt(TierSeats::usableMib).reversed()
			.thenComparing(TierSeats::tierName)
			.thenComparing(TierSeats::tierId);

	/**
	 * 장비 한 대의 카드에 둔 자리를 티어별로 더한다.
	 * maxInstances는 그 장비의 동시 인스턴스 상한(측정 전에는 null), activeInstances는 그 장비의 활성 인스턴스 수다.
	 */
	public static List<TierSeats> ofNode(Integer maxInstances, long activeInstances, Collection<CardSeat> seats) {
		Map<Long, List<CardSeat>> byTier = new LinkedHashMap<>();
		for (CardSeat seat : seats) {
			byTier.computeIfAbsent(seat.tierId(), id -> new ArrayList<>()).add(seat);
		}
		return byTier.values().stream().map(cards -> {
			CardSeat tier = cards.get(0);
			long slots = cards.stream().mapToLong(CardSeat::slots).sum();
			long used = cards.stream().mapToLong(CardSeat::used).sum();
			long free = cards.stream().mapToLong(card -> Math.max(card.slots() - card.used(), 0)).sum();
			return new TierSeats(tier.tierId(), tier.tierName(), tier.color(), tier.usableMib(), tier.tierEnabled(),
					SlotMath.nodeTotal(slots, maxInstances), (int) used,
					SlotMath.nodeAvailable(free, maxInstances, activeInstances));
		}).sorted(LARGER_FIRST).toList();
	}
}
