package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeRef;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuCard;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import lombok.RequiredArgsConstructor;

/** 관리자 화면의 카드 그림: 카드마다 쓰고 있는 양, 남은 양, 단편화, 놓을 수 있는 선택지 */
@Service
@RequiredArgsConstructor
public class CardViewService {

	private final PlacementService placementService;
	private final TierRepository tierRepository;

	@Transactional(readOnly = true)
	public List<GpuCard> list(Long nodeId) {
		List<Tier> options = tierRepository.findAllOptions().stream().filter(Tier::isEnabled).toList();
		Map<Long, Integer> bands = PlacementService.upperBands(options);
		return placementService.cards(nodeId).stream().map(card -> of(card, options, bands)).toList();
	}

	public static GpuCard of(CardUse card, List<Tier> options, Map<Long, Integer> bands) {
		List<Tier> mine = options.stream().filter(option -> option.allowsGrade(card.grade())).toList();
		// 남은 양이 이 티어의 가장 작은 나눠 쓰는 선택지보다 작으면 단편화(쓸 수 없는 나머지)다. 빈 카드는 통째로 쓸 수 있으므로 넣지 않는다
		int smallest = mine.stream().filter(option -> !option.isWhole()).mapToInt(card::needMib).min().orElse(Integer.MAX_VALUE);
		boolean wholeTaken = card.occupants().stream().anyMatch(CardUse.Occupant::whole);
		long leftover = !card.empty() && !wholeTaken && card.freeMib() > 0 && card.freeMib() < smallest ? card.freeMib() : 0;
		List<GpuCard.OptionRoom> rooms = mine.stream()
				.map(option -> new GpuCard.OptionRoom(option.getId(), option.getName(), option.getColor(), option.getKind(),
						option.getCardCount(), card.room(option, bands.get(option.getId()))))
				.toList();
		return GpuCard.of(card, NodeRef.of(card.gpu().getNode(), card.nodeOnline()), leftover, rooms);
	}
}
