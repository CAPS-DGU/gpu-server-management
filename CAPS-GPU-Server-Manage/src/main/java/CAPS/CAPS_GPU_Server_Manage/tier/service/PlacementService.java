package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuRepository;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.PlacementRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import lombok.RequiredArgsConstructor;

/**
 * 배치. 카드마다 자리를 미리 정하지 않고, 카드의 빈 메모리로 정한다(정상원 결정, 2026-11-30).
 * - 나눠 쓰는 선택지(SLICE): 같은 티어의 카드 중 빈 메모리가 필요량 이상인 카드. 빈 메모리가 가장 적은 카드부터(통째로 쓸 카드를 남긴다).
 * - 통째로 쓰는 선택지(WHOLE): 같은 티어의 빈 카드 중 범위에 드는 카드(CardUse.inBand). 한 장비의 같은 모델 카드 cardCount장. 메모리가 작은 카드부터.
 * 실제로 어느 카드에 놓을지는 Runner가 고르고 배치 보고(PROVISIONING)를 백엔드가 다시 확인한다. 이 클래스의 값은 같은 규칙으로 계산한 것이다.
 */
@Service
@RequiredArgsConstructor
public class PlacementService {

	private final GpuRepository gpuRepository;
	private final NodeRepository nodeRepository;
	private final PlacementRepository placementRepository;
	private final TierRepository tierRepository;
	private final AppProperties properties;
	private final Clock clock;

	/** 지금 가장 알맞은 카드들. 없으면 빈 Optional */
	public record Fit(List<CardUse> cards) {
		public CardUse first() {
			return cards.get(0);
		}
	}

	/** 카드와 그 카드의 활성 인스턴스. nodeId가 null이면 전체(장비 이름순, 카드 번호순) */
	@Transactional(readOnly = true)
	public List<CardUse> cards(Long nodeId) {
		Instant now = clock.instant();
		Map<Long, List<CardUse.Occupant>> occupants = placementRepository.findOccupantsByGpu();
		Map<Long, Long> activeByNode = nodeRepository.countActiveInstancesByNode();
		return gpuRepository.findAllWithNodeAndModel(nodeId).stream()
				.map(gpu -> {
					Node node = gpu.getNode();
					Integer max = node.getMaxInstances();
					boolean full = max != null && activeByNode.getOrDefault(node.getId(), 0L) >= max;
					return new CardUse(gpu, node.isOnline(now, properties.node().offlineSeconds()), full,
							occupants.getOrDefault(gpu.getId(), List.of()));
				})
				.toList();
	}

	/**
	 * 통째로 쓰는 선택지의 범위 상한(GiB, 이 값 미만). 같은 티어의 켜진 통째 선택지 중 VRAM이 바로 위인 것이고 없으면 null(상한 없음).
	 * 결과는 선택지 id별이다. 나눠 쓰는 선택지는 넣지 않는다.
	 */
	@Transactional(readOnly = true)
	public Map<Long, Integer> upperBands() {
		return upperBands(tierRepository.findAllOptions());
	}

	public static Map<Long, Integer> upperBands(List<Tier> options) {
		Map<Long, Integer> bands = new LinkedHashMap<>();
		for (Tier option : options) {
			if (!option.isWhole() || option.getGrade() == null) {
				continue;
			}
			Integer upper = options.stream()
					.filter(other -> other.isWhole() && other.isEnabled() && other.getGrade() != null
							&& other.getGrade().getId().equals(option.getGrade().getId())
							&& other.getVramGib() > option.getVramGib())
					.map(Tier::getVramGib)
					.min(Integer::compare)
					.orElse(null);
			bands.put(option.getId(), upper);
		}
		return bands;
	}

	/** 지금 이 선택지를 놓을 가장 알맞은 카드들 */
	public static Optional<Fit> best(Tier option, Integer upperGib, List<CardUse> cards) {
		if (!option.isWhole()) {
			return cards.stream()
					.filter(card -> card.room(option, null) > 0)
					.min(Comparator.comparingLong(CardUse::freeMib)
							.thenComparingInt(CardUse::nominalGib)
							.thenComparing(card -> card.gpu().getNode().getId())
							.thenComparingInt(card -> card.gpu().getDeviceIndex()))
					.map(card -> new Fit(List.of(card)));
		}
		return groups(cards.stream().filter(card -> card.room(option, upperGib) > 0).toList()).stream()
				.filter(group -> group.size() >= option.getCardCount())
				.min(Comparator.comparingInt((List<CardUse> group) -> group.get(0).nominalGib())
						.thenComparing(group -> group.get(0).gpu().getNode().getId()))
				.map(group -> new Fit(group.subList(0, option.getCardCount())));
	}

	/** 지금 이 선택지를 더 받을 수 있는 수 */
	public static int room(Tier option, Integer upperGib, List<CardUse> cards) {
		if (!option.isWhole()) {
			return cards.stream().mapToInt(card -> card.room(option, null)).sum();
		}
		return groups(cards.stream().filter(card -> card.room(option, upperGib) > 0).toList()).stream()
				.mapToInt(group -> group.size() / option.getCardCount())
				.sum();
	}

	/** 지금 자리가 없어도, 운영 중인 장비에 이 선택지를 받을 수 있는 카드가 있는지 */
	public static Optional<Fit> everFits(Tier option, Integer upperGib, List<CardUse> cards) {
		return fitAmong(option, cards.stream().filter(card -> card.canEverHost(option, upperGib)).toList());
	}

	/** 점검 모드인 장비가 운영을 재개하면 이 선택지를 받을 수 있는 카드가 있는지 */
	private static Optional<Fit> fitsAfterMaintenance(Tier option, Integer upperGib, List<CardUse> cards) {
		return fitAmong(option, cards.stream().filter(card -> card.couldHostAfterMaintenance(option, upperGib)).toList());
	}

	private static Optional<Fit> fitAmong(Tier option, List<CardUse> hosts) {
		if (!option.isWhole()) {
			return hosts.stream().min(Comparator.comparingInt(CardUse::nominalGib)).map(card -> new Fit(List.of(card)));
		}
		return groups(hosts).stream()
				.filter(group -> group.size() >= option.getCardCount())
				.min(Comparator.comparingInt((List<CardUse> group) -> group.get(0).nominalGib()))
				.map(group -> new Fit(group.subList(0, option.getCardCount())));
	}

	/** 같은 장비의 같은 모델 카드끼리 묶는다(카드 번호순) */
	private static List<List<CardUse>> groups(List<CardUse> cards) {
		Map<String, List<CardUse>> groups = cards.stream()
				.sorted(Comparator.comparing((CardUse card) -> card.gpu().getNode().getId())
						.thenComparingInt(card -> card.gpu().getDeviceIndex()))
				.collect(Collectors.groupingBy(card -> card.gpu().getNode().getId() + "/" + card.gpu().getModel().getId(),
						LinkedHashMap::new, Collectors.toList()));
		return new ArrayList<>(groups.values());
	}

	/** 선택지의 지금 상태, 더 만들 수 있는 수, 놓일 카드의 안내 */
	public record OptionView(CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState state, int room,
			CAPS.CAPS_GPU_Server_Manage.tier.dto.CardHint hint) {
	}

	public static OptionView view(Tier option, Integer upperGib, List<CardUse> cards) {
		boolean offered = option.isEnabled() && option.getGrade() != null && option.getGrade().isOffered();
		if (!offered) {
			return new OptionView(CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState.UNAVAILABLE, 0, null);
		}
		Optional<Fit> now = best(option, upperGib, cards);
		if (now.isPresent()) {
			return new OptionView(CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState.AVAILABLE,
					room(option, upperGib, cards), hintOf(option, now.get()));
		}
		Optional<Fit> ever = everFits(option, upperGib, cards);
		if (ever.isPresent()) {
			// 받을 수 있는 카드가 모두 잠시 쉬는 장비에 있으면 자리가 찬 것이 아니라 서버 점검이다
			boolean allAway = cards.stream().filter(card -> card.canEverHost(option, upperGib)).allMatch(CardUse::away);
			return new OptionView(allAway ? CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState.MAINTENANCE
					: CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState.FULL, 0, hintOf(option, ever.get()));
		}
		return fitsAfterMaintenance(option, upperGib, cards)
				.map(fit -> new OptionView(CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState.MAINTENANCE, 0,
						hintOf(option, fit)))
				.orElseGet(() -> new OptionView(CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState.UNAVAILABLE, 0, null));
	}

	private static CAPS.CAPS_GPU_Server_Manage.tier.dto.CardHint hintOf(Tier option, Fit fit) {
		return new CAPS.CAPS_GPU_Server_Manage.tier.dto.CardHint(fit.first().gpu().getModel().getName(),
				fit.cards().size(), !option.isWhole());
	}

	/** 나눠 쓰는 인스턴스의 연산 상한(%): 차지하는 메모리의 비율. 연산 제한을 끈 선택지와 통째로 쓰는 선택지는 null */
	public static Integer computeLimitOf(Tier option, Gpu gpu) {
		if (option.isWhole() || option.getComputeMode() != CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode.SHARE) {
			return null;
		}
		int need = option.getUsableMib() + gpu.getModel().getLossMib() + gpu.getModel().getMarginMib();
		return (int) Math.max(1, Math.min(100, (long) need * 100 / Math.max(gpu.getPoolMib(), 1)));
	}
}
