package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 카드 한 장을 나눈 결과와 장비의 티어별 자리. 숫자는 API 명세서 7.2·7.3의 응답 예와 ERD 7장의 예시 계획이다. */
class CardPlanTest {

	private static final int TOLERANCE = 1;

	@Test
	@DisplayName("4080 SUPER를 medium 1 + small 1 + micro 2로 나누면 명세서의 응답 예와 같은 값이 나온다")
	void documentedCard() {
		// 입력의 순서와 관계없이 가용 크기가 큰 티어부터 놓인다
		CardPlan plan = CardPlan.of(15904, 256, 64, List.of(
				seat(1L, 11L, "v2.micro", 1664, 2, 1),
				seat(1L, 12L, "v2.small", 3648, 1, 1),
				seat(1L, 13L, "v2.medium", 7616, 1, 1)));

		assertThat(plan.lines()).extracting(CardPlan.Line::tierId).containsExactly(13L, 12L, 11L);
		assertThat(plan.lines()).extracting(CardPlan.Line::needMib).containsExactly(7936, 3968, 1984);
		assertThat(plan.lines()).extracting(line -> line.sharePct().toPlainString())
				.containsExactly("49.9", "24.9", "12.5");
		assertThat(plan.lines()).extracting(CardPlan.Line::computeLimitPct).containsExactly(50, 25, 12);
		assertThat(plan.lines()).extracting(CardPlan.Line::computeBonusSlots).containsExactly(0, 0, 1);
		assertThat(plan.plannedMib()).isEqualTo(15872);
		assertThat(plan.plannedPct()).isEqualByComparingTo("99.8");
		assertThat(plan.unplannedMib()).isEqualTo(32);
		assertThat(plan.overflowMib()).isZero();
		assertThat(plan.fits(TOLERANCE)).isTrue();
	}

	@Test
	@DisplayName("풀이 줄어 자리가 넘치게 된 카드는 남는 양이 0이고 넘치는 양이 따로 나온다")
	void overflowingCard() {
		CardPlan plan = CardPlan.of(7000, 160, 64,
				List.of(seat(1L, 21L, "v1.micro", 1664, 2, 0), seat(1L, 22L, "v1.small", 3648, 1, 0)));

		assertThat(plan.plannedMib()).isEqualTo(7648);
		assertThat(plan.unplannedMib()).isZero();
		assertThat(plan.overflowMib()).isEqualTo(648);
		assertThat(plan.fits(TOLERANCE)).isFalse();
		assertThat(CardPlan.of(7000, 160, 64, List.of()).isEmpty()).isTrue();
	}

	@Test
	@DisplayName("장비의 티어별 자리는 카드마다 정한 자리의 합이고, 동시 인스턴스 상한에 맞춰 잘린다")
	void nodeSeats() {
		// gpu-a6000의 예시 계획: GPU 0에 large 2 + medium 1 + small 2, GPU 1에 large 2 + medium 2. large 하나가 사용 중이다
		List<CardSeat> seats = List.of(
				seat(4L, 34L, "v3.large", 15552, 2, 1), seat(4L, 33L, "v3.medium", 7616, 1, 0),
				seat(4L, 32L, "v3.small", 3648, 2, 0),
				seat(5L, 34L, "v3.large", 15552, 2, 0), seat(5L, 33L, "v3.medium", 7616, 2, 0));

		assertThat(TierSeats.ofNode(16, 1, seats))
				.extracting(TierSeats::tierName, TierSeats::total, TierSeats::used, TierSeats::available)
				.containsExactly(
						tuple("v3.large", 4, 1, 3),
						tuple("v3.medium", 3, 0, 3),
						tuple("v3.small", 2, 0, 2));
		// 상한이 3이고 이미 하나가 떠 있으면, 어느 티어든 둘까지만 더 띄울 수 있다
		assertThat(TierSeats.ofNode(3, 1, seats))
				.extracting(TierSeats::total, TierSeats::available)
				.containsExactly(tuple(3, 2), tuple(3, 2),
						tuple(2, 2));
	}

	private static CardSeat seat(Long gpuId, Long tierId, String name, int usableMib, int slots, int used) {
		return new CardSeat(gpuId, tierId, name, TierColor.GRAY, usableMib, true, slots, used);
	}
}
