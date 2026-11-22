package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.SlotMath.Seats;

/** 카드 나누기와 장비의 자리 계산(SlotMath, TierSeats). 숫자는 ERD 5장과 7장, API 명세서 7.3과 7.4의 예 그대로다. */
class SlotMathTest {

	private static final int TOLERANCE = 1;

	/** 카드의 풀 / 카드 모델의 손실 / 여유분 */
	private record Card(int pool, int loss, int margin) {

		int need(int usableMib) {
			return SlotMath.needMib(usableMib, loss, margin);
		}
	}

	private static final Card RTX_4080_SUPER = new Card(15904, 256, 64);
	private static final Card RTX_A6000 = new Card(48538, 352, 64);
	private static final Card RTX_3060 = new Card(11891, 192, 64);
	private static final Card RTX_2060_SUPER = new Card(7784, 160, 64);

	/** 티어의 가용 크기 */
	private static final int LARGE = 15552;
	private static final int MEDIUM = 7616;
	private static final int SMALL = 3648;
	private static final int MICRO = 1664;

	@ParameterizedTest(name = "{0}")
	@MethodSource("needs")
	@DisplayName("필요량은 가용 크기 + 손실 + 여유분이고, 비율은 풀 대비 필요량을 소수 첫째 자리까지 나타낸 값이다")
	void needAndShare(String label, Card card, int usableMib, int needMib, String sharePct) {
		assertThat(card.need(usableMib)).isEqualTo(needMib);
		assertThat(SlotMath.pct(needMib, card.pool())).isEqualByComparingTo(sharePct);
	}

	static Stream<Arguments> needs() {
		return Stream.of(
				arguments("4080 SUPER medium", RTX_4080_SUPER, MEDIUM, 7936, "49.9"),
				arguments("4080 SUPER small", RTX_4080_SUPER, SMALL, 3968, "24.9"),
				arguments("4080 SUPER micro", RTX_4080_SUPER, MICRO, 1984, "12.5"),
				arguments("A6000 large", RTX_A6000, LARGE, 15968, "32.9"),
				arguments("A6000 medium", RTX_A6000, MEDIUM, 8032, "16.5"),
				arguments("A6000 small", RTX_A6000, SMALL, 4064, "8.4"),
				arguments("3060 medium", RTX_3060, MEDIUM, 7872, "66.2"),
				arguments("3060 small", RTX_3060, SMALL, 3904, "32.8"),
				arguments("3060 micro", RTX_3060, MICRO, 1920, "16.1"),
				arguments("2060 SUPER small", RTX_2060_SUPER, SMALL, 3872, "49.7"),
				arguments("2060 SUPER micro", RTX_2060_SUPER, MICRO, 1888, "24.3"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("seedPlans")
	@DisplayName("예시 계획은 모두 들어가고, 계획량과 비율이 ERD 7장의 표와 같다")
	void seedPlansFit(String label, Card card, List<Seats> plan, long plannedMib, String plannedPct, long leftMib) {
		assertThat(SlotMath.plannedMib(plan)).isEqualTo(plannedMib);
		assertThat(SlotMath.pct(plannedMib, card.pool())).isEqualByComparingTo(plannedPct);
		assertThat(card.pool() - plannedMib).isEqualTo(leftMib);
		assertThat(SlotMath.fits(card.pool(), plan, TOLERANCE)).isTrue();
	}

	static Stream<Arguments> seedPlans() {
		return Stream.of(
				arguments("gpu-4080s: medium 1 + small 1 + micro 2", RTX_4080_SUPER,
						List.of(seats(RTX_4080_SUPER, MEDIUM, 1), seats(RTX_4080_SUPER, SMALL, 1),
								seats(RTX_4080_SUPER, MICRO, 2)),
						15872L, "99.8", 32L),
				arguments("gpu-a6000 GPU 0: large 2 + medium 1 + small 2", RTX_A6000,
						List.of(seats(RTX_A6000, LARGE, 2), seats(RTX_A6000, MEDIUM, 1), seats(RTX_A6000, SMALL, 2)),
						48096L, "99.1", 442L),
				arguments("gpu-a6000 GPU 1: large 2 + medium 2", RTX_A6000,
						List.of(seats(RTX_A6000, LARGE, 2), seats(RTX_A6000, MEDIUM, 2)), 48000L, "98.9", 538L),
				arguments("gpu-3060: small 2 + micro 2", RTX_3060,
						List.of(seats(RTX_3060, SMALL, 2), seats(RTX_3060, MICRO, 2)), 11648L, "98.0", 243L),
				arguments("gpu-2060s: small 1 + micro 2", RTX_2060_SUPER,
						List.of(seats(RTX_2060_SUPER, SMALL, 1), seats(RTX_2060_SUPER, MICRO, 2)), 7648L, "98.3", 136L),
				arguments("gpu-2060s: small 1 (공간이 남아도 된다)", RTX_2060_SUPER,
						List.of(seats(RTX_2060_SUPER, SMALL, 1)), 3872L, "49.7", 3912L));
	}

	@Test
	@DisplayName("자리의 합이 풀을 넘으면 들어가지 않는다")
	void overflowingPlansDoNotFit() {
		// 2060 SUPER에 micro 2 + small 2: 11,520MiB로 풀을 3,736MiB 초과한다
		List<Seats> tooMany = List.of(seats(RTX_2060_SUPER, MICRO, 2), seats(RTX_2060_SUPER, SMALL, 2));
		assertThat(SlotMath.plannedMib(tooMany)).isEqualTo(11520);
		assertThat(SlotMath.plannedMib(tooMany) - RTX_2060_SUPER.pool()).isEqualTo(3736);
		assertThat(SlotMath.fits(RTX_2060_SUPER.pool(), tooMany, TOLERANCE)).isFalse();

		// 가용 7,616인 티어는 필요량이 7,840이라 2060 SUPER에 한 개도 들어가지 않는다(56MiB 초과)
		List<Seats> tooLarge = List.of(seats(RTX_2060_SUPER, MEDIUM, 1));
		assertThat(SlotMath.plannedMib(tooLarge) - RTX_2060_SUPER.pool()).isEqualTo(56);
		assertThat(SlotMath.fits(RTX_2060_SUPER.pool(), tooLarge, TOLERANCE)).isFalse();
	}

	@Test
	@DisplayName("자리마다 허용치 1MiB까지는 모자라도 통과하고, 그보다 크면 통과하지 못한다")
	void smallerTolerance() {
		int pool = RTX_2060_SUPER.pool();
		// 두 자리가 풀을 반씩 나눠 쓴다. 자리마다 1MiB씩 크면(합 2MiB 초과) 통과한다
		assertThat(SlotMath.fits(pool, List.of(new Seats(pool / 2, 2)), TOLERANCE)).isTrue();
		assertThat(SlotMath.fits(pool, List.of(new Seats(pool / 2 + 1, 2)), TOLERANCE)).isTrue();
		assertThat(SlotMath.fits(pool, List.of(new Seats(pool / 2 + 2, 2)), TOLERANCE)).isFalse();
		// 허용치를 0으로 두면 1MiB의 초과도 허용하지 않는다
		assertThat(SlotMath.fits(pool, List.of(new Seats(pool / 2 + 1, 2)), 0)).isFalse();
	}

	@Test
	@DisplayName("카드를 한 티어로만 채울 때 들어가는 자리 수. 0이면 카드보다 큰 티어다")
	void maxSlots() {
		assertThat(SlotMath.maxSlots(RTX_3060.pool(), RTX_3060.need(SMALL), TOLERANCE)).isEqualTo(3);
		assertThat(SlotMath.maxSlots(RTX_3060.pool(), RTX_3060.need(MEDIUM), TOLERANCE)).isEqualTo(1);
		assertThat(SlotMath.maxSlots(RTX_2060_SUPER.pool(), RTX_2060_SUPER.need(MEDIUM), TOLERANCE)).isZero();
		assertThat(SlotMath.maxSlots(RTX_4080_SUPER.pool(), RTX_4080_SUPER.need(MICRO), TOLERANCE)).isEqualTo(8);
		assertThat(SlotMath.maxSlots(RTX_A6000.pool(), RTX_A6000.need(LARGE), TOLERANCE)).isEqualTo(3);
	}

	@Test
	@DisplayName("장비의 자리는 동시 인스턴스 상한을, 빈 자리는 더 실행할 수 있는 수를 넘지 않는다")
	void nodeSeatsAreCappedByMaxInstances() {
		// 상한 5인 장비의 카드에 자리 8개를 지정했다
		assertThat(SlotMath.nodeTotal(8, 5)).isEqualTo(5);
		assertThat(SlotMath.nodeTotal(3, 5)).isEqualTo(3);
		// 빈 자리가 6개여도, 활성 인스턴스가 이미 4개면 하나만 더 실행할 수 있다
		assertThat(SlotMath.nodeAvailable(6, 5, 4)).isEqualTo(1);
		assertThat(SlotMath.nodeAvailable(2, 5, 1)).isEqualTo(2);
		assertThat(SlotMath.nodeAvailable(2, 5, 7)).isZero();
		// 상한이 아직 없는 장비(측정 전)는 자르지 않는다
		assertThat(SlotMath.nodeTotal(8, null)).isEqualTo(8);
		assertThat(SlotMath.nodeAvailable(6, null, 4)).isEqualTo(6);
	}

	@Test
	@DisplayName("장비의 티어별 자리는 카드마다 지정한 자리의 합이고, 동시 인스턴스 상한에 맞춰 잘린다")
	void nodeSeatsSumTheCards() {
		// gpu-a6000의 예시 계획: GPU 0에 large 2 + medium 1 + small 2, GPU 1에 large 2 + medium 2. large 하나가 사용 중이다
		List<CardSeat> plan = List.of(
				cardSeat(4L, 34L, "v3.large", LARGE, 2, 1), cardSeat(4L, 33L, "v3.medium", MEDIUM, 1, 0),
				cardSeat(4L, 32L, "v3.small", SMALL, 2, 0),
				cardSeat(5L, 34L, "v3.large", LARGE, 2, 0), cardSeat(5L, 33L, "v3.medium", MEDIUM, 2, 0));

		assertThat(TierSeats.ofNode(16, 1, plan))
				.extracting(TierSeats::tierName, TierSeats::total, TierSeats::used, TierSeats::available)
				.containsExactly(
						tuple("v3.large", 4, 1, 3),
						tuple("v3.medium", 3, 0, 3),
						tuple("v3.small", 2, 0, 2));
		// 상한이 3이고 이미 하나가 실행 중이면, 어느 티어든 둘까지만 더 실행할 수 있다
		assertThat(TierSeats.ofNode(3, 1, plan))
				.extracting(TierSeats::total, TierSeats::available)
				.containsExactly(tuple(3, 2), tuple(3, 2), tuple(2, 2));
	}

	private static Seats seats(Card card, int usableMib, int slots) {
		return new Seats(card.need(usableMib), slots);
	}

	/** 카드에 둔 한 티어의 자리. used는 그중 사용 중인 수다 */
	private static CardSeat cardSeat(Long gpuId, Long tierId, String name, int usableMib, int slots, int used) {
		return new CardSeat(gpuId, tierId, name, TierColor.GRAY, usableMib, true, slots, used);
	}
}
