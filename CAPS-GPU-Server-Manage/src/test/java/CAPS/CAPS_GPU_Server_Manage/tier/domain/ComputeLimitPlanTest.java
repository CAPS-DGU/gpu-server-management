package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeLimitPlan.Bundle;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeLimitPlan.Limit;

/** 자리의 연산 상한(ComputeLimitPlan). */
class ComputeLimitPlanTest {

	/** 티어의 id. 값 자체에는 의미가 없다 */
	private static final long LARGE = 1;
	private static final long MEDIUM = 2;
	private static final long SMALL = 3;
	private static final long MICRO = 4;

	@ParameterizedTest(name = "{0}")
	@MethodSource("documentedPlans")
	@DisplayName("자리마다 풀 대비 필요량(%)을 버림한 값에, 남은 %를 큰 티어의 자리부터 1씩 나눠 준다. 모두 더하면 100이다")
	void documentedPlans(String label, int poolMib, List<Bundle> bundles, Map<Long, Limit> expected) {
		Map<Long, Limit> limits = ComputeLimitPlan.of(poolMib, bundles);

		assertThat(limits).containsExactlyInAnyOrderEntriesOf(expected);
		assertThat(bundles.stream().mapToInt(bundle -> {
			Limit limit = limits.get(bundle.tierId());
			return bundle.slots() * limit.limitPct() + limit.bonusSlots();
		}).sum()).isEqualTo(100);
	}

	static Stream<Arguments> documentedPlans() {
		// 필요량 = 가용 크기 + 손실 + 여유분. 아래 주석의 숫자는 자리별 연산 상한이다. 가운뎃점은 티어를, 쉼표는 같은 티어의 자리를 나눈다
		return Stream.of(
				// 버림한 값 49 · 24 · 12, 12 → 남은 3 → 50 · 25 · 13, 12
				arguments("4080 SUPER: medium 1 + small 1 + micro 2", 15904,
						List.of(medium(7936, 1), small(3968, 1), micro(1984, 2)),
						Map.of(MEDIUM, new Limit(50, 0), SMALL, new Limit(25, 0), MICRO, new Limit(12, 1))),
				// 32, 32 · 16 · 8, 8 → 남은 4 → 33, 33 · 17 · 9, 8
				arguments("A6000 GPU 0: large 2 + medium 1 + small 2", 48538,
						List.of(large(15968, 2), medium(8032, 1), small(4064, 2)),
						Map.of(LARGE, new Limit(33, 0), MEDIUM, new Limit(17, 0), SMALL, new Limit(8, 1))),
				// 32, 32 · 16, 16 → 남은 4 → 33, 33 · 17, 17
				arguments("A6000 GPU 1: large 2 + medium 2", 48538, List.of(large(15968, 2), medium(8032, 2)),
						Map.of(LARGE, new Limit(33, 0), MEDIUM, new Limit(17, 0))),
				arguments("3060: small 2 + micro 2", 11891, List.of(small(3904, 2), micro(1920, 2)),
						Map.of(SMALL, new Limit(33, 0), MICRO, new Limit(17, 0))),
				// 49 · 24, 24 → 남은 3 → 50 · 25, 25
				arguments("2060 SUPER: small 1 + micro 2", 7784, List.of(small(3872, 1), micro(1888, 2)),
						Map.of(SMALL, new Limit(50, 0), MICRO, new Limit(25, 0))),
				// 덜 채운 카드도 남은 %를 모두 나눠 준다. 12, 12 → 남은 76 → 50, 50
				arguments("4080 SUPER(덜 채운 예): micro 2", 15904, List.of(micro(1984, 2)),
						Map.of(MICRO, new Limit(50, 0))),
				// 자리가 하나뿐이면 100이다. 49 → 남은 51 → 100
				arguments("2060 SUPER(덜 채운 예): small 1", 7784, List.of(small(3872, 1)),
						Map.of(SMALL, new Limit(100, 0))));
	}

	@Test
	@DisplayName("입력 순서와 관계없이 가용 크기가 큰 티어부터, 크기가 같으면 이름순으로 남은 %를 받는다")
	void largerTierThenNameFirst() {
		// 세 자리가 33씩이고 남은 1은 하나만 받는다
		Bundle b = new Bundle(11L, "v1.b", 300, 330, 1);
		Bundle a = new Bundle(12L, "v1.a", 300, 330, 1);
		Bundle smaller = new Bundle(13L, "v0.tiny", 200, 330, 1);
		assertThat(ComputeLimitPlan.of(1000, List.of(smaller, b, a)))
				.containsExactlyInAnyOrderEntriesOf(
						Map.of(12L, new Limit(34, 0), 11L, new Limit(33, 0), 13L, new Limit(33, 0)));

		// 작은 티어를 앞에 넣어도 큰 티어가 먼저 받는다
		assertThat(ComputeLimitPlan.of(15904, List.of(micro(1984, 2), small(3968, 1), medium(7936, 1))))
				.containsExactlyInAnyOrderEntriesOf(
						Map.of(MEDIUM, new Limit(50, 0), SMALL, new Limit(25, 0), MICRO, new Limit(12, 1)));
	}

	@Test
	@DisplayName("버림한 값이 0이면 1로 올린다")
	void zeroBecomesOne() {
		// A6000에 필요량 400MiB(0.8%)인 자리 100개: 모두 1이고 남은 %가 없다
		assertThat(ComputeLimitPlan.of(48538, List.of(micro(400, 100)))).containsEntry(MICRO, new Limit(1, 0));
		// 자리가 없는 카드는 결과가 비어 있다
		assertThat(ComputeLimitPlan.of(48538, List.of())).isEmpty();
	}

	private static Bundle large(int needMib, int slots) {
		return new Bundle(LARGE, "v3.large", 15552, needMib, slots);
	}

	private static Bundle medium(int needMib, int slots) {
		return new Bundle(MEDIUM, "v2.medium", 7616, needMib, slots);
	}

	private static Bundle small(int needMib, int slots) {
		return new Bundle(SMALL, "v2.small", 3648, needMib, slots);
	}

	private static Bundle micro(int needMib, int slots) {
		return new Bundle(MICRO, "v2.micro", 1664, needMib, slots);
	}
}
