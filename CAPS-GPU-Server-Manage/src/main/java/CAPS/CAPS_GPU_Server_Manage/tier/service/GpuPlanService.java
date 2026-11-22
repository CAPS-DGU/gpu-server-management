package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.dto.CardSnapshot;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeService;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardSeat;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuTier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuCard;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuSlice;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.PutGpuTiersRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.GpuTierRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 그래픽카드 목록과 카드 나누기(API 명세서 7.3). 카드 한 장을 티어별 개수로 나누고, 정한 개수가 곧 자리다.
 * 저장되는 조건은 자리의 합이 카드의 풀에 들어가는 것 하나다. 공간이 남는 것은 막지 않는다.
 * 잠그는 순서는 언제나 티어 다음에 카드다(티어 크기 수정과 같은 순서라 서로를 기다리다 멈추지 않는다).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GpuPlanService {

	private final GpuTierRepository gpuTierRepository;
	private final TierRepository tierRepository;
	private final NodeService nodeService;
	private final AppProperties properties;

	/** 그래픽카드 목록. 장비 이름순, 그 안에서는 카드 번호순이다. nodeId를 주면 그 장비의 카드만 온다. */
	@Transactional(readOnly = true)
	public List<GpuCard> list(Long nodeId) {
		List<CardSnapshot> cards = nodeService.findCards(nodeId);
		Map<Long, List<GpuSlice>> slices = gpuTierRepository
				.findSlicesByGpu(cards.stream().map(card -> card.gpu().getId()).toList());
		return cards.stream()
				.map(card -> GpuCard.of(card, slices.getOrDefault(card.gpu().getId(), List.of())))
				.toList();
	}

	/** 그 카드를 본문대로 나눈다. 본문에 없는 티어는 그 카드에서 빠진다. */
	@Transactional
	public GpuCard assign(Long adminId, Long gpuId, PutGpuTiersRequest request) {
		Map<Long, Integer> slotsByTier = new LinkedHashMap<>();
		for (PutGpuTiersRequest.TierSlots entry : request.tiers()) {
			if (slotsByTier.put(entry.tierId(), entry.slots()) != null) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 티어를 두 번 지정할 수 없습니다.");
			}
		}
		nodeService.requireCardEditable(gpuId);
		// 이 카드에 두려는 티어의 크기가 확인과 저장 사이에 바뀌지 않게 잠근다. 티어를 먼저, 카드를 그다음에 잠근다
		List<Tier> tiers = tierRepository.findAllWithShareLock(slotsByTier.keySet());
		if (tiers.size() != slotsByTier.size()) {
			throw new ApiException(ErrorCode.NOT_FOUND, "티어를 찾을 수 없습니다.");
		}
		CardSnapshot card = nodeService.lockCard(gpuId);

		// 줄이거나 빼려는 티어의 자리가 사용 중인 수보다 적어지면 안 된다
		for (CardPlan.Line line : card.plan().lines()) {
			if (slotsByTier.getOrDefault(line.tierId(), 0) < line.used()) {
				throw new ApiException(ErrorCode.GPU_TIER_IN_USE, "%s 티어의 자리 %d개가 사용 중이어서 그보다 적게 줄일 수 없습니다."
						.formatted(line.seat().tierName(), line.used()));
			}
		}
		List<CardSeat> seats = tiers.stream()
				.map(tier -> seatOf(gpuId, tier, slotsByTier.get(tier.getId()),
						card.plan().lineOf(tier.getId()).map(CardPlan.Line::used).orElse(0)))
				.toList();
		requireFits(card, seats);

		// 본문에 없는 줄은 지우고, 있는 줄은 자리 수를 맞추고, 없던 줄은 넣는다
		Set<Long> kept = new HashSet<>();
		for (GpuTier row : gpuTierRepository.findByIdGpuId(gpuId)) {
			Integer slots = slotsByTier.get(row.getTierId());
			if (slots == null) {
				gpuTierRepository.delete(row);
			} else {
				row.changeSlots(slots);
				kept.add(row.getTierId());
			}
		}
		slotsByTier.forEach((tierId, slots) -> {
			if (!kept.contains(tierId)) {
				gpuTierRepository.save(GpuTier.of(gpuId, tierId, slots));
			}
		});
		gpuTierRepository.flush();
		log.info("카드 나누기 gpuId={} slotsByTier={} adminId={}", gpuId, slotsByTier, adminId);
		// 연산 상한은 저장하지 않는다. 방금 저장한 자리로 다시 읽어 계산해 담는다
		return GpuCard.of(nodeService.getCard(gpuId),
				gpuTierRepository.findSlicesByGpu(List.of(gpuId)).getOrDefault(gpuId, List.of()));
	}

	/**
	 * 그 카드의 자리를 바꾸려고 잠근다. 없는 카드면 404, 측정 중인 장비의 카드면 409다.
	 * 새 티어를 만들면서 카드에 자리를 더할 때(TierService) 티어를 저장하기 전에 부른다.
	 */
	@Transactional
	public CardSnapshot lockForPlan(Long gpuId) {
		nodeService.requireCardEditable(gpuId);
		return nodeService.lockCard(gpuId);
	}

	/** 잠가 둔 카드에 새 티어의 자리를 더한다. 그 카드에 들어가지 않으면 409이고, 부른 쪽의 저장도 함께 되돌아간다. */
	@Transactional
	public void addSeats(CardSnapshot card, Tier tier, int slots) {
		Long gpuId = card.gpu().getId();
		List<CardSeat> seats = new ArrayList<>(card.plan().seats());
		seats.add(seatOf(gpuId, tier, slots, 0));
		requireFits(card, seats);
		gpuTierRepository.save(GpuTier.of(gpuId, tier.getId(), slots));
	}

	/** 자리의 합이 카드에 들어가는지 본다. 넘치면 얼마나 넘는지를 메시지에 적는다. */
	private void requireFits(CardSnapshot card, List<CardSeat> seats) {
		CardPlan plan = card.planWith(seats);
		if (!plan.fits(properties.tier().smallerToleranceMib())) {
			throw new ApiException(ErrorCode.GPU_PLAN_TOO_LARGE,
					"지정한 자리의 필요량 합계가 그래픽카드의 풀보다 %,dMiB 큽니다(필요량 합계 %,dMiB, 풀 %,dMiB)."
							.formatted(plan.overflowMib(), plan.plannedMib(), plan.poolMib()));
		}
	}

	private static CardSeat seatOf(Long gpuId, Tier tier, int slots, int used) {
		return new CardSeat(gpuId, tier.getId(), tier.getName(), tier.getColor(), tier.getUsableMib(), tier.isEnabled(),
				slots, used);
	}
}
