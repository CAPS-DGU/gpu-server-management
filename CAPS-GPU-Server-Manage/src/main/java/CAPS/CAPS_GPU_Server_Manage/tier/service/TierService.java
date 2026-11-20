package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;
import CAPS.CAPS_GPU_Server_Manage.node.dto.CardSnapshot;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeService;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardSeat;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.SlotMath;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.AdminTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.CreateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierCard;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierGpuShare;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierListResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierMatch;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.UpdateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.GpuTierRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 티어: 사용자용 목록, 관리자용 목록·추가·수정. 삭제는 없다(끈다).
 * 티어는 한 줄에 하나씩 있는 상품이고, 어느 카드에 자리를 몇 개 둘지는 카드 나누기(GpuPlanService)로 정한다.
 * 크기·요율·연산 제한을 고쳐도 이미 만든 인스턴스는 복사해 둔 값을 쓴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TierService {

	private final TierRepository tierRepository;
	private final GpuTierRepository gpuTierRepository;
	private final GpuPlanService gpuPlanService;
	private final SeatService seatService;
	private final NodeService nodeService;
	private final AppProperties properties;

	/**
	 * 생성 화면에 보일 티어. 노출 중인 티어만, 수강생에게는 실습 티어만 준다.
	 * 자리가 0인 티어도 숨기지 않는다(화면이 흐리게 보인다).
	 */
	@Transactional(readOnly = true)
	public TierListResponse listForUser(Role role) {
		boolean student = role == Role.STUDENT;
		Map<Long, SeatService.Seats> seats = seatService.countByTier();
		List<TierCard> tiers = tierRepository.findAllInListOrder(true, student).stream()
				.map(tier -> {
					SeatService.Seats tierSeats = seats.getOrDefault(tier.getId(), SeatService.Seats.NONE);
					return TierCard.of(tier, tierSeats.total(), tierSeats.available());
				})
				.toList();
		// 수강생에게는 빈 자리가 있는 첫 실습 티어를 미리 골라 준다. 그 밖에는 화면이 고른다
		Long defaultTierId = !student ? null
				: tiers.stream().filter(tier -> tier.availableSlots() > 0).map(TierCard::id).findFirst().orElse(null);
		return new TierListResponse(defaultTierId, tiers);
	}

	/** 인스턴스를 만들 때 고른 티어를 읽는다. 고를 수 있는 티어인지는 부르는 쪽이 본다. */
	@Transactional(readOnly = true)
	public Optional<Tier> findById(Long tierId) {
		return tierRepository.findById(tierId);
	}

	/** 관리자용 목록. 꺼진 티어도 온다. gpuId를 주면 티어마다 그 카드에서 본 값(match)이 함께 온다. */
	@Transactional(readOnly = true)
	public List<AdminTierResponse> listAll(Long gpuId) {
		List<CardSnapshot> cards = nodeService.findCards(null);
		CardSnapshot matchCard = gpuId == null ? null
				: cards.stream().filter(card -> card.gpu().getId().equals(gpuId)).findFirst()
						.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "그래픽카드를 찾을 수 없습니다."));
		Map<Long, Long> activeInstances = tierRepository.countActiveInstancesByTier();
		return tierRepository.findAllInListOrder(false, false).stream()
				.map(tier -> AdminTierResponse.of(tier, activeInstances.getOrDefault(tier.getId(), 0L),
						sharesOf(tier, cards), matchCard == null ? null : matchOf(tier, matchCard)))
				.toList();
	}

	/** 티어를 추가한다. gpuId를 주면 같은 트랜잭션에서 그 카드에 자리를 더하고, 들어가지 않으면 티어도 만들지 않는다. */
	@Transactional
	public AdminTierResponse create(Long adminId, CreateTierRequest request) {
		String name = request.name().strip();
		if (tierRepository.existsByName(name)) {
			throw new ApiException(ErrorCode.TIER_NAME_DUPLICATED);
		}
		// 순서는 카드 잠금, 티어 저장, 자리 더하기다
		CardSnapshot card = request.gpuId() == null ? null : gpuPlanService.lockForPlan(request.gpuId());
		Tier tier = saveUniqueName(Tier.of(name,
				request.color() == null ? TierColor.GRAY : request.color(),
				request.usableMib(),
				request.computeMode() == null ? ComputeMode.SHARE : request.computeMode(),
				request.diskQuotaGb(),
				scaled(request.creditPerHour() == null ? BigDecimal.ZERO : request.creditPerHour()),
				Boolean.TRUE.equals(request.practice()),
				request.enabled() == null || request.enabled()));
		if (card != null) {
			gpuPlanService.addSeats(card, tier, request.slots() == null ? 1 : request.slots());
		}
		log.info("티어 추가 tierId={} usableMib={} gpuId={} adminId={}", tier.getId(), tier.getUsableMib(),
				request.gpuId(), adminId);
		return toResponse(tier);
	}

	/**
	 * 보낸 칸만 바꾼다. 크기를 바꾸면 이 티어의 자리를 둔 카드마다 자리의 합이 여전히 들어가는지 다시 본다.
	 * 넘치게 되는 카드가 있으면 아무것도 바꾸지 않는다.
	 */
	@Transactional
	public AdminTierResponse update(Long adminId, Long tierId, UpdateTierRequest request) {
		// 같은 티어를 고치는 요청과, 이 티어의 자리를 카드에 두려는 요청이 차례로 지나가게 한다
		Tier tier = tierRepository.findWithLockById(tierId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "티어를 찾을 수 없습니다."));
		String name = request.name() == null ? null : request.name().strip();
		boolean renames = name != null && !name.equals(tier.getName());
		if (renames && tierRepository.existsByNameAndIdNot(name, tierId)) {
			throw new ApiException(ErrorCode.TIER_NAME_DUPLICATED);
		}
		boolean resizes = request.usableMib() != null && request.usableMib() != tier.getUsableMib();
		if (resizes) {
			requireFitsEverywhere(tier, request.usableMib());
		}

		// 실제로 달라진 칸만 고치고, 무엇이 바뀌었는지 로그에 남긴다
		List<String> changed = new ArrayList<>();
		if (renames) {
			tier.rename(name);
			changed.add("name");
		}
		if (request.color() != null && request.color() != tier.getColor()) {
			tier.changeColor(request.color());
			changed.add("color");
		}
		if (resizes) {
			tier.resize(request.usableMib());
			changed.add("usableMib");
		}
		if (request.computeMode() != null && request.computeMode() != tier.getComputeMode()) {
			tier.changeComputeMode(request.computeMode());
			changed.add("computeMode");
		}
		if (request.diskQuotaGb() != null && request.diskQuotaGb() != tier.getDiskQuotaGb()) {
			tier.changeDiskQuotaGb(request.diskQuotaGb());
			changed.add("diskQuotaGb");
		}
		if (request.creditPerHour() != null && request.creditPerHour().compareTo(tier.getCreditPerHour()) != 0) {
			tier.changeCreditPerHour(scaled(request.creditPerHour()));
			changed.add("creditPerHour");
		}
		if (request.practice() != null && request.practice() != tier.isPractice()) {
			tier.changePractice(request.practice());
			changed.add("practice");
		}
		if (request.enabled() != null && request.enabled() != tier.isEnabled()) {
			tier.changeEnabled(request.enabled());
			changed.add("enabled");
		}
		if (!changed.isEmpty()) {
			saveUniqueName(tier);
			log.info("티어 수정 tierId={} changed={} usableMib={} computeMode={} enabled={} adminId={}", tierId, changed,
					tier.getUsableMib(), tier.getComputeMode(), tier.isEnabled(), adminId);
		}
		return toResponse(tier);
	}

	/**
	 * 이 티어의 자리를 둔 카드를 모두 id 순서로 잠그고, 새 크기로도 자리의 합이 들어가는지 본다.
	 * 넘치는 카드가 있으면 409이고 메시지에 어느 카드인지 적는다.
	 */
	private void requireFitsEverywhere(Tier tier, int usableMib) {
		int tolerance = properties.tier().smallerToleranceMib();
		List<String> overflowing = new ArrayList<>();
		for (CardSnapshot card : nodeService.lockCards(gpuTierRepository.findGpuIdsByTierId(tier.getId()))) {
			List<CardSeat> resized = card.plan().seats().stream()
					.map(seat -> seat.tierId().equals(tier.getId()) ? new CardSeat(seat.gpuId(), seat.tierId(),
							seat.tierName(), seat.color(), usableMib, seat.tierEnabled(), seat.slots(), seat.used())
							: seat)
					.toList();
			CardPlan plan = card.planWith(resized);
			if (!plan.fits(tolerance)) {
				overflowing.add("%s(%,dMiB 넘침)".formatted(card.label(), plan.overflowMib()));
			}
		}
		if (!overflowing.isEmpty()) {
			throw new ApiException(ErrorCode.GPU_PLAN_TOO_LARGE, "이 크기로는 정해 둔 자리가 들어가지 않는 그래픽카드가 있습니다: "
					+ String.join(", ", overflowing) + ". 그 카드의 자리를 먼저 줄여 주세요.");
		}
	}

	/** 바로 DB에 써서, 먼저 확인할 때는 없던 이름이 그사이 생긴 경우(유일 제약)를 여기서 중복으로 답한다. */
	private Tier saveUniqueName(Tier tier) {
		try {
			return tierRepository.saveAndFlush(tier);
		} catch (DataIntegrityViolationException e) {
			if (DbConstraints.isUniqueViolation(e)) {
				throw new ApiException(ErrorCode.TIER_NAME_DUPLICATED);
			}
			throw e;
		}
	}

	private AdminTierResponse toResponse(Tier tier) {
		return AdminTierResponse.of(tier, tierRepository.countActiveInstancesByTier().getOrDefault(tier.getId(), 0L),
				sharesOf(tier, nodeService.findCards(null)), null);
	}

	/** 이 티어의 자리를 둔 카드를 모델별로 묶는다. 비율은 그 모델의 카드 가운데 풀이 가장 작은 카드로 구한다. */
	private static List<TierGpuShare> sharesOf(Tier tier, List<CardSnapshot> cards) {
		Map<Long, List<CardSnapshot>> byModel = new LinkedHashMap<>();
		cards.stream()
				.filter(card -> card.plan().lineOf(tier.getId()).isPresent())
				.sorted((a, b) -> Long.compare(a.gpu().getModel().getId(), b.gpu().getModel().getId()))
				.forEach(card -> byModel.computeIfAbsent(card.gpu().getModel().getId(), id -> new ArrayList<>())
						.add(card));
		return byModel.values().stream().map(sameModel -> {
			GpuModel model = sameModel.get(0).gpu().getModel();
			int smallestPool = sameModel.stream().mapToInt(card -> card.gpu().getPoolMib()).min().orElse(0);
			int slots = sameModel.stream()
					.mapToInt(card -> card.plan().lineOf(tier.getId()).map(CardPlan.Line::slots).orElse(0))
					.sum();
			int needMib = SlotMath.needMib(tier.getUsableMib(), model.getLossMib(), model.getMarginMib());
			return new TierGpuShare(model.getName(), sameModel.size(), SlotMath.pct(needMib, smallestPool), slots);
		}).toList();
	}

	/** 그 카드에서 본 이 티어. 자리를 두지 않은 티어도 필요량과 들어가는 수를 계산해 준다. */
	private TierMatch matchOf(Tier tier, CardSnapshot card) {
		GpuModel model = card.gpu().getModel();
		int needMib = SlotMath.needMib(tier.getUsableMib(), model.getLossMib(), model.getMarginMib());
		int poolMib = card.gpu().getPoolMib();
		return new TierMatch(card.plan().lineOf(tier.getId()).map(CardPlan.Line::slots).orElse(0),
				card.plan().lineOf(tier.getId()).map(CardPlan.Line::used).orElse(0), needMib,
				SlotMath.pct(needMib, poolMib),
				SlotMath.maxSlots(poolMib, needMib, properties.tier().smallerToleranceMib()));
	}

	/** 크레딧은 언제나 소수 둘째 자리까지 적는다 */
	private static BigDecimal scaled(BigDecimal creditPerHour) {
		return creditPerHour.setScale(2, RoundingMode.HALF_UP);
	}
}
