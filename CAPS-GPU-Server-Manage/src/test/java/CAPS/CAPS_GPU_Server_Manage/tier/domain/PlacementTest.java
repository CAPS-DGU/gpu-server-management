package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeUpdateState;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuCard;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState;
import CAPS.CAPS_GPU_Server_Manage.tier.service.CardViewService;
import CAPS.CAPS_GPU_Server_Manage.tier.service.PlacementService;

/** 빈 메모리에 따른 배치(CardUse, PlacementService), 티어 규칙(GpuGrade). 실제 카드의 측정값을 쓴다 */
class PlacementTest {

	private static final AtomicLong IDS = new AtomicLong(1);

	private final GpuGrade mini = grade("Mini", 1, "0.2", "GTX 16, RTX 20");
	private final GpuGrade entry = grade("Entry", 2, "0.25", "RTX 30");
	private final GpuGrade pro = grade("Pro", 5, "0.3", "RTX A5000, RTX A6000, RTX 6000 Ada");

	private final Tier entry4 = option(entry, TierKind.SLICE, 4, 1);
	private final Tier entry6 = option(entry, TierKind.SLICE, 6, 1);
	private final Tier entry12 = option(entry, TierKind.WHOLE, 12, 1);
	private final Tier entry24 = option(entry, TierKind.WHOLE, 24, 1);
	private final Tier pro16 = option(pro, TierKind.SLICE, 16, 1);
	private final Tier pro24 = option(pro, TierKind.WHOLE, 24, 1);
	private final Tier pro48 = option(pro, TierKind.WHOLE, 48, 1);
	private final Tier pro2x48 = option(pro, TierKind.WHOLE, 48, 2);
	private final List<Tier> options = List.of(entry4, entry6, entry12, entry24, pro16, pro24, pro48, pro2x48);

	private final GpuModel rtx3060 = model("NVIDIA GeForce RTX 3060", 12288, 256, 64, entry);
	private final GpuModel a6000 = model("NVIDIA RTX A6000", 49140, 416, 64, pro);
	private final Node gpu1 = node("gpu1");
	private final Node csdc = node("a6000");
	private final Gpu card3060 = gpu(gpu1, rtx3060, 0, 11891);
	private final Gpu a6000Card0 = gpu(csdc, a6000, 0, 48538);
	private final Gpu a6000Card1 = gpu(csdc, a6000, 1, 48538);

	@Test
	@DisplayName("카드에 적힌 메모리는 총 VRAM을 GiB로 반올림한 값이다")
	void nominal() {
		assertThat(a6000.nominalGib()).isEqualTo(48);
		assertThat(rtx3060.nominalGib()).isEqualTo(12);
		assertThat(GpuModel.of("x", 8192, 0, 0).nominalGib()).isEqualTo(8);
	}

	@Test
	@DisplayName("나눠 쓰는 선택지는 빈 메모리에 필요량(가용 + 손실 + 여유분)이 들어가는 만큼 놓인다")
	void sliceRoom() {
		CardUse empty = use(card3060);
		assertThat(empty.needMib(entry4)).isEqualTo(4096 + 256 + 64);
		assertThat(empty.room(entry4, null)).isEqualTo(2);
		assertThat(empty.room(entry6, null)).isEqualTo(1);
		// 다른 티어의 선택지는 놓이지 않는다
		assertThat(empty.room(pro16, null)).isZero();

		CardUse one6 = use(card3060, slice(entry6, 6144 + 256));
		assertThat(one6.freeMib()).isEqualTo(11891 - 6464);
		assertThat(one6.room(entry4, null)).isEqualTo(1);
		assertThat(one6.room(entry6, null)).isZero();
	}

	@Test
	@DisplayName("통째로 쓰는 선택지는 빈 카드 중 범위(이 VRAM 이상, 바로 위 선택지 미만)에 드는 카드에 놓인다")
	void wholeBand() {
		var bands = PlacementService.upperBands(options);
		assertThat(bands.get(entry12.getId())).isEqualTo(24);
		assertThat(bands.get(entry24.getId())).isNull();
		assertThat(bands.get(pro24.getId())).isEqualTo(48);
		assertThat(bands.get(pro48.getId())).isNull();

		List<CardUse> cards = List.of(use(card3060), use(a6000Card0), use(a6000Card1));
		assertThat(PlacementService.room(entry12, bands.get(entry12.getId()), cards)).isEqualTo(1);
		// RTX 3060(12 GB)은 24 GB 선택지의 범위가 아니고, A6000(48 GB)은 Pro 24 GB의 범위(24 이상 48 미만)가 아니다
		assertThat(PlacementService.view(entry24, null, cards).state()).isEqualTo(OptionState.UNAVAILABLE);
		assertThat(PlacementService.view(pro24, 48, cards).state()).isEqualTo(OptionState.UNAVAILABLE);
		assertThat(PlacementService.room(pro48, null, cards)).isEqualTo(2);
		assertThat(PlacementService.room(pro2x48, null, cards)).isEqualTo(1);
		var view = PlacementService.view(pro2x48, null, cards);
		assertThat(view.state()).isEqualTo(OptionState.AVAILABLE);
		assertThat(view.hint().model()).isEqualTo("NVIDIA RTX A6000");
		assertThat(view.hint().cards()).isEqualTo(2);
		assertThat(view.hint().shared()).isFalse();
	}

	@Test
	@DisplayName("카드 한 장에 나눠 쓰는 인스턴스가 있으면 두 장짜리는 자리가 없고(FULL), 나눠 쓰는 것은 그 카드부터 채운다")
	void bestFitKeepsWholeCardsFree() {
		List<CardUse> cards = List.of(use(a6000Card0, slice(pro16, 16384 + 416)), use(a6000Card1));
		assertThat(PlacementService.room(pro48, null, cards)).isEqualTo(1);
		assertThat(PlacementService.room(pro2x48, null, cards)).isZero();
		var view = PlacementService.view(pro2x48, null, cards);
		assertThat(view.state()).isEqualTo(OptionState.FULL);
		assertThat(view.hint().cards()).isEqualTo(2);
		// 16 GB는 빈 메모리가 적은 0번 카드에 먼저 놓인다(1번 카드를 통째로 쓸 수 있게 남긴다)
		var best = PlacementService.best(pro16, null, cards).orElseThrow();
		assertThat(best.first().gpu().getDeviceIndex()).isZero();
	}

	@Test
	@DisplayName("통째로 쓰는 인스턴스가 있는 카드에는 아무것도 더 놓이지 않는다")
	void wholeTakesTheCard() {
		CardUse taken = use(a6000Card1, whole(pro48, 48538 - 64));
		assertThat(taken.usedMib()).isEqualTo(48538);
		assertThat(taken.freeMib()).isZero();
		assertThat(taken.room(pro16, null)).isZero();
		assertThat(taken.room(pro48, null)).isZero();
	}

	@Test
	@DisplayName("받을 서버가 모두 보고가 끊겼거나 업데이트 중이거나 점검 모드이면 FULL이 아니라 MAINTENANCE이다")
	void awayNodeIsMaintenance() {
		List<CardUse> cards = List.of(new CardUse(card3060, false, false, List.of()));
		assertThat(PlacementService.room(entry4, null, cards)).isZero();
		assertThat(PlacementService.view(entry4, null, cards).state()).isEqualTo(OptionState.MAINTENANCE);
		assertThat(PlacementService.view(entry4, null, cards).hint().model()).isEqualTo("NVIDIA GeForce RTX 3060");

		// 업데이트 중
		ReflectionTestUtils.setField(gpu1, "updateState", NodeUpdateState.UPDATING);
		assertThat(PlacementService.view(entry4, null, List.of(use(card3060))).state()).isEqualTo(OptionState.MAINTENANCE);
		ReflectionTestUtils.setField(gpu1, "updateState", null);
		assertThat(PlacementService.view(entry4, null, List.of(use(card3060))).state()).isEqualTo(OptionState.AVAILABLE);

		// 점검 모드: 운영 중이 아니어도 돌아올 서버이므로 UNAVAILABLE이 아니다
		ReflectionTestUtils.setField(gpu1, "status", NodeStatus.DRAINING);
		assertThat(PlacementService.view(entry4, null, List.of(use(card3060))).state()).isEqualTo(OptionState.MAINTENANCE);
		assertThat(PlacementService.view(pro16, null, List.of(use(card3060))).state()).isEqualTo(OptionState.UNAVAILABLE);
		ReflectionTestUtils.setField(gpu1, "status", NodeStatus.ACTIVE);

		// 받을 서버 중 하나라도 운영 중이면, 자리가 없을 때 FULL이다
		Node other = node("gpu2");
		Gpu otherCard = gpu(other, rtx3060, 0, 11891);
		CardUse taken = use(otherCard, whole(entry12, 11891));
		assertThat(PlacementService.view(entry4, null, List.of(new CardUse(card3060, false, false, List.of()), taken)).state())
				.isEqualTo(OptionState.FULL);
		// 제공하지 않는 티어의 선택지는 UNAVAILABLE이다
		ReflectionTestUtils.setField(entry, "offered", false);
		assertThat(PlacementService.view(entry4, null, List.of(use(card3060))).state()).isEqualTo(OptionState.UNAVAILABLE);
	}

	@Test
	@DisplayName("연산 상한은 SHARE인 나눠 쓰는 선택지에만, 차지하는 메모리의 비율로 정한다")
	void computeLimit() {
		assertThat(PlacementService.computeLimitOf(entry4, card3060)).isNull();
		Tier shared = option(entry, TierKind.SLICE, 4, 1);
		shared.changeComputeMode(ComputeMode.SHARE);
		assertThat(PlacementService.computeLimitOf(shared, card3060)).isEqualTo(4416 * 100 / 11891);
		assertThat(PlacementService.computeLimitOf(pro48, a6000Card0)).isNull();
	}

	@Test
	@DisplayName("남았지만 이 티어의 가장 작은 나눠 쓰는 선택지도 들어가지 않는 양은 단편화로 보인다")
	void leftover() {
		CardUse two = use(card3060, slice(entry6, 6144 + 256), slice(entry4, 4096 + 256));
		GpuCard view = CardViewService.of(two, options, PlacementService.upperBands(options));
		assertThat(view.freeMib()).isEqualTo(11891 - 6464 - 4416);
		assertThat(view.leftoverMib()).isEqualTo(view.freeMib());
		assertThat(view.slices()).hasSize(2);
		// 빈 카드는 단편화가 아니다(통째로 쓸 수 있다)
		assertThat(CardViewService.of(use(card3060), options, PlacementService.upperBands(options)).leftoverMib()).isZero();
	}

	@Test
	@DisplayName("티어 규칙은 카드 모델 이름 일부를 대소문자 없이 찾는다")
	void rules() {
		assertThat(entry.matches("NVIDIA GeForce RTX 3060")).isTrue();
		assertThat(mini.matches("NVIDIA GeForce RTX 2060 SUPER")).isTrue();
		assertThat(pro.matches("NVIDIA RTX A6000")).isTrue();
		assertThat(entry.matches("NVIDIA RTX A6000")).isFalse();
		assertThat(GpuGrade.normalizeRules(" rtx 30 ,, RTX 30, A100 ")).isEqualTo("rtx 30, RTX 30, A100");
		assertThat(grade("x", 9, "1", "  ").rules()).isEmpty();
	}

	@Test
	@DisplayName("선택지의 이름과 요율은 티어에서 정한다")
	void optionNameAndPrice() {
		assertThat(pro2x48.getName()).isEqualTo("Pro 2 × 48 GB");
		assertThat(pro2x48.getCreditPerHour()).isEqualByComparingTo("28.80");
		assertThat(entry6.getName()).isEqualTo("Entry 6 GB");
		assertThat(entry6.getCreditPerHour()).isEqualByComparingTo("1.50");
		assertThat(entry6.getUsableMib()).isEqualTo(6144);
		assertThat(option(entry, TierKind.SLICE, 4, 3).getCardCount()).isEqualTo(1);
	}

	// ── 만들기 ──

	private static GpuGrade grade(String name, int rank, String rate, String rules) {
		GpuGrade g = GpuGrade.of(name, rank, null, new BigDecimal(rate), true, rules);
		ReflectionTestUtils.setField(g, "id", IDS.getAndIncrement());
		return g;
	}

	private static Tier option(GpuGrade grade, TierKind kind, int vram, int cards) {
		Tier t = Tier.option(grade, kind, vram, cards, 20, ComputeMode.UNLIMITED, false, true);
		ReflectionTestUtils.setField(t, "id", IDS.getAndIncrement());
		return t;
	}

	private static GpuModel model(String name, int vram, int loss, int margin, GpuGrade grade) {
		GpuModel m = GpuModel.of(name, vram, loss, margin);
		ReflectionTestUtils.setField(m, "id", IDS.getAndIncrement());
		m.applyRule(grade);
		return m;
	}

	private static Node node(String name) {
		Node n = Node.discovered("machine-" + name, name, name, Instant.now());
		ReflectionTestUtils.setField(n, "id", IDS.getAndIncrement());
		ReflectionTestUtils.setField(n, "status", NodeStatus.ACTIVE);
		return n;
	}

	private static Gpu gpu(Node node, GpuModel model, int index, int pool) {
		Gpu g = Gpu.of(node, model, index, "GPU-" + node.getName() + "-" + index, pool);
		ReflectionTestUtils.setField(g, "id", IDS.getAndIncrement());
		return g;
	}

	private static CardUse use(Gpu gpu, CardUse.Occupant... occupants) {
		return new CardUse(gpu, true, false, new ArrayList<>(List.of(occupants)));
	}

	private static CardUse.Occupant slice(Tier option, int vramLimitMib) {
		return new CardUse.Occupant(IDS.getAndIncrement(), null, "s", InstanceStatus.RUNNING, 1L, "s", "s", option.getId(),
				option.getName(), option.getColor(), false, 1, vramLimitMib, null);
	}

	private static CardUse.Occupant whole(Tier option, int vramLimitMib) {
		return new CardUse.Occupant(IDS.getAndIncrement(), null, "w", InstanceStatus.RUNNING, 1L, "w", "w", option.getId(),
				option.getName(), option.getColor(), true, option.getCardCount(), vramLimitMib, null);
	}
}
