package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 카드 한 장의 자리마다 적용되는 연산 상한(%)을 구한다.
 * 관리자가 입력하는 값이 아니고, 카드를 나눈 결과(자리 수, 티어의 크기, 카드의 풀)에 따라 정해진다. 저장하지 않고 그때그때 계산한다.
 *
 * 1. 자리마다 floor(필요량 ÷ 풀 × 100)을 구한다. 0이면 1로 올린다(HAMi-core는 0을 제한 없음으로 해석한다).
 * 2. 100에서 자리별 값의 합계를 뺀 것이 남은 %다.
 * 3. 남은 %를 1씩 나눠 준다. 가용 크기가 큰 티어의 자리부터(같으면 이름순) 차례로 주고, 한 바퀴를 돌고도 남으면 처음부터 다시 돈다.
 *
 * 한 카드에서 같은 티어의 자리는 값이 같거나 1만 다르다. 그래서 결과는 티어마다 낮은 값 하나와 1%를 더 받는 자리 수다.
 */
public final class ComputeLimitPlan {

	/** 가용 크기가 큰 티어가 먼저, 같으면 이름순 */
	private static final Comparator<Bundle> LARGER_FIRST = Comparator.comparingInt(Bundle::usableMib).reversed()
			.thenComparing(Bundle::tierName)
			.thenComparing(Bundle::tierId);

	private ComputeLimitPlan() {
	}

	/** 연산 상한을 계산할 때의 입력. 카드에 지정한 한 티어의 자리 묶음이다 */
	public record Bundle(Long tierId, String tierName, int usableMib, int needMib, int slots) {
	}

	/** 한 티어의 자리에 적용되는 연산 상한. bonusSlots개의 자리는 limitPct보다 1%를 더 받는다 */
	public record Limit(int limitPct, int bonusSlots) {
	}

	/** 티어 id별 연산 상한. 순서는 남은 %를 받는 순서(가용 크기가 큰 것부터)다. */
	public static Map<Long, Limit> of(int poolMib, Collection<Bundle> bundles) {
		List<Bundle> ordered = bundles.stream().filter(bundle -> bundle.slots() > 0).sorted(LARGER_FIRST).toList();
		long totalSlots = 0;
		long floored = 0;
		for (Bundle bundle : ordered) {
			totalSlots += bundle.slots();
			floored += (long) bundle.slots() * base(poolMib, bundle.needMib());
		}
		Map<Long, Limit> limits = new LinkedHashMap<>();
		if (totalSlots == 0) {
			return limits;
		}
		long rest = Math.max(100 - floored, 0);
		// 남은 %를 자리 수로 나눠 모든 자리에 똑같이 주는 값(everyone)과, 앞에서부터 한 자리에 1씩 더 주는 나머지(remainder)
		long everyone = rest / totalSlots;
		long remainder = rest % totalSlots;
		for (Bundle bundle : ordered) {
			int limit = (int) (base(poolMib, bundle.needMib()) + everyone);
			long extra = Math.min(remainder, bundle.slots());
			remainder -= extra;
			// 묶음의 자리가 모두 1을 더 받으면 낮은 값 자체가 올라간다. 일부만 받으면 받은 자리 수를 따로 기록한다
			limits.put(bundle.tierId(),
					extra == bundle.slots() ? new Limit(limit + 1, 0) : new Limit(limit, (int) extra));
		}
		return limits;
	}

	/** 자리 하나가 풀에서 차지하는 비율의 소수점 이하를 버린 값. 1 ~ 100 범위로 맞춘다 */
	private static long base(int poolMib, int needMib) {
		if (poolMib <= 0) {
			return 100;
		}
		return Math.min(Math.max((long) needMib * 100 / poolMib, 1), 100);
	}
}
