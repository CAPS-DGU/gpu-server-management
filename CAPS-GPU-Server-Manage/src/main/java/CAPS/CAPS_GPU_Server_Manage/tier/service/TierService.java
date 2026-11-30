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
 * 티어: 사용자용 목록과 관리자용 목록, 추가, 수정. 삭제는 없다(비활성화한다).
 * 티어는 행 하나가 상품 하나이고, 어느 카드에 자리를 몇 개 지정할지는 카드 나누기(GpuPlanService)로 정한다.
 * 가용 크기, 요율, 디스크 할당량은 인스턴스를 만들 때, 연산 상한은 카드에 배치될 때 인스턴스에 기록한다. 티어를 수정해도 이미 기록된 값은 바뀌지 않는다.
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
	private final CAPS.CAPS_GPU_Server_Manage.tier.repository.GpuGradeRepository gradeRepository;
	private final CAPS.CAPS_GPU_Server_Manage.setting.service.SettingService settingService;

	/**
	 * 생성 화면에 표시할 티어. 활성화된 티어만, 수강생에게는 실습 티어만 반환한다.
	 * 자리가 0인 티어도 숨기지 않는다(화면에서 흐리게 표시한다).
	 */
	@Transactional(readOnly = true)
	public TierListResponse listForUser(Role role) {
		boolean student = role == Role.STUDENT;
		Map<Long, SeatService.Seats> seats = seatService.countByTier();
		// 크기마다 자리가 있는 카드 모델(운영 중인 장비의 카드)
		Map<Long, java.util.Set<String>> models = new java.util.HashMap<>();
		// 카드를 나눠 쓰는 사양(같은 크기의 자리가 그 카드에 둘 이상 들어감): 실행 시간 상한이 있다
		java.util.Set<Long> shared = new java.util.HashSet<>();
		int tolerance = properties.tier().smallerToleranceMib();
		for (CardSnapshot card : nodeService.findCards(null)) {
			if (card.gpu().getNode().getStatus() != CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus.ACTIVE) {
				continue;
			}
			card.plan().lines().forEach(line -> {
				models.computeIfAbsent(line.tierId(), id -> new java.util.TreeSet<>()).add(card.gpu().getModel().getName());
				if (SlotMath.maxSlots(card.gpu().getPoolMib(), line.needMib(), tolerance) >= 2) {
					shared.add(line.tierId());
				}
			});
		}
		java.time.Duration limit = settingService.runTimeLimit();
		Integer limitHours = limit == null ? null : (int) limit.toHours();
		List<TierCard> tiers = tierRepository.findAllInListOrder(true, student).stream()
				.map(tier -> {
					SeatService.Seats tierSeats = seats.getOrDefault(tier.getId(), SeatService.Seats.NONE);
					return TierCard.of(tier, tierSeats.total(), tierSeats.available(),
							List.copyOf(models.getOrDefault(tier.getId(), java.util.Set.of())),
							shared.contains(tier.getId()) ? limitHours : null);
				})
				.toList();
		// 수강생에게는 빈 자리가 있는 첫 실습 티어를 미리 선택해 준다. 그 밖에는 화면이 선택한다
		Long defaultTierId = !student ? null
				: tiers.stream().filter(tier -> tier.availableSlots() > 0).map(TierCard::id).findFirst().orElse(null);
		return new TierListResponse(defaultTierId, tiers);
	}

	/** 인스턴스를 만들 때 선택한 티어를 조회한다. 선택할 수 있는 티어인지는 호출하는 쪽에서 확인한다. */
	@Transactional(readOnly = true)
	public Optional<Tier> findById(Long tierId) {
		return tierRepository.findById(tierId);
	}

	/** 관리자용 목록. 비활성화된 티어도 포함한다. gpuId를 지정하면 티어마다 해당 카드에서 본 값(match)을 함께 반환한다. */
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

	/** 티어를 추가한다. gpuId를 지정하면 같은 트랜잭션에서 해당 카드에 자리를 추가하고, 들어가지 않으면 티어도 만들지 않는다. */
	@Transactional
	public AdminTierResponse create(Long adminId, CreateTierRequest request) {
		String name = request.name().strip();
		if (tierRepository.existsByName(name)) {
			throw new ApiException(ErrorCode.TIER_NAME_DUPLICATED);
		}
		// 카드를 먼저 잠근다. 없는 카드나 측정 중인 장비의 카드면 티어를 저장하기 전에 거절된다
		CardSnapshot card = request.gpuId() == null ? null : gpuPlanService.lockForPlan(request.gpuId());
		Tier tier = saveUniqueName(Tier.of(name,
				request.color() == null ? TierColor.GRAY : request.color(),
				request.usableMib(),
				request.computeMode() == null ? ComputeMode.SHARE : request.computeMode(),
				request.diskQuotaGb(),
				scaled(request.creditPerHour() == null ? BigDecimal.ZERO : request.creditPerHour()),
				Boolean.TRUE.equals(request.practice()),
				request.enabled() == null || request.enabled()));
		if (request.gradeIds() != null && !request.gradeIds().isEmpty()) {
			tier.changeGrades(grades(request.gradeIds()));
		}
		if (card != null) {
			gpuPlanService.addSeats(card, tier, request.slots() == null ? 1 : request.slots());
		}
		log.info("티어 추가 tierId={} usableMib={} gpuId={} adminId={}", tier.getId(), tier.getUsableMib(),
				request.gpuId(), adminId);
		return toResponse(tier);
	}

	/**
	 * 보낸 필드만 바꾼다. 크기를 바꾸면 이 티어의 자리를 지정한 카드마다 자리의 필요량 합계가 여전히 들어가는지 다시 확인한다.
	 * 풀을 초과하게 되는 카드가 있으면 아무것도 바꾸지 않는다.
	 */
	@Transactional
	public AdminTierResponse update(Long adminId, Long tierId, UpdateTierRequest request) {
		// 같은 티어를 수정하는 요청과, 이 티어의 자리를 카드에 지정하려는 요청이 순서대로 처리되게 한다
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

		// 실제로 달라진 필드만 수정하고, 무엇이 바뀌었는지 로그에 남긴다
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
		if (request.gradeIds() != null && !sameGrades(tier, request.gradeIds())) {
			tier.changeGrades(grades(request.gradeIds()));
			removeSeatsOutsideGrades(tier);
			changed.add("grades");
		}
		if (!changed.isEmpty()) {
			saveUniqueName(tier);
			log.info("티어 수정 tierId={} changed={} usableMib={} computeMode={} enabled={} adminId={}", tierId, changed,
					tier.getUsableMib(), tier.getComputeMode(), tier.isEnabled(), adminId);
		}
		return toResponse(tier);
	}

	/**
	 * 이 티어의 자리를 지정한 카드를 모두 id 순서로 잠그고, 새 크기로도 자리의 필요량 합계가 들어가는지 확인한다.
	 * 들어가지 않는 카드가 있으면 409 예외를 던지고, 어느 카드인지 메시지에 담는다.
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
				overflowing.add("%s(%,dMiB 초과)".formatted(card.label(), plan.overflowMib()));
			}
		}
		if (!overflowing.isEmpty()) {
			throw new ApiException(ErrorCode.GPU_PLAN_TOO_LARGE, "이 크기로는 지정한 자리가 들어가지 않는 그래픽카드가 있습니다: "
					+ String.join(", ", overflowing) + ". 해당 카드의 자리를 먼저 줄여 주세요.");
		}
	}

	private List<CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade> grades(List<Long> ids) {
		List<CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade> found = gradeRepository.findAllById(ids);
		if (found.size() != new java.util.HashSet<>(ids).size()) {
			throw new ApiException(ErrorCode.NOT_FOUND, "등급을 찾을 수 없습니다.");
		}
		return found;
	}

	private static boolean sameGrades(Tier tier, List<Long> ids) {
		return tier.getGrades().stream().map(CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade::getId)
				.collect(java.util.stream.Collectors.toSet()).equals(new java.util.HashSet<>(ids));
	}

	/**
	 * 등급이 바뀌어 이제 둘 수 없는 카드에서 이 크기의 자리를 지운다. 그 자리에 실행 중인 인스턴스가 있으면 아무것도 바꾸지 않고 409를 던진다
	 * (인스턴스가 끝난 뒤에 바꾸도록). 위 등급으로 넘기지 않으므로 지운 만큼 자리가 줄어든다.
	 */
	private void removeSeatsOutsideGrades(Tier tier) {
		List<String> busy = new ArrayList<>();
		for (CardSnapshot card : nodeService.lockCards(gpuTierRepository.findGpuIdsByTierId(tier.getId()))) {
			if (tier.allowsGrade(card.gpu().getModel().getGrade())) {
				continue;
			}
			int used = card.plan().lineOf(tier.getId()).map(CardPlan.Line::used).orElse(0);
			if (used > 0) {
				busy.add("%s(%d개 사용 중)".formatted(card.label(), used));
			} else {
				gpuTierRepository.findByIdGpuId(card.gpu().getId()).stream()
						.filter(row -> row.getTierId().equals(tier.getId()))
						.forEach(gpuTierRepository::delete);
			}
		}
		if (!busy.isEmpty()) {
			throw new ApiException(ErrorCode.GPU_TIER_IN_USE, "이 등급에 들지 않는 카드에서 이 크기의 인스턴스가 실행 중입니다: "
					+ String.join(", ", busy) + ". 끝난 뒤에 바꿔 주세요.");
		}
	}

	/** 바로 DB에 저장한다. 중복 확인을 통과한 뒤에 다른 요청이 같은 이름을 먼저 저장했으면 여기서 유니크 제약 위반이 발생하고, 이름 중복 오류(409)로 바꿔 던진다. */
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

	/** 이 티어의 자리를 지정한 카드를 모델별로 묶는다. 비율은 같은 모델의 카드 중 풀이 가장 작은 카드 기준으로 구한다. */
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

	/** 카드에서 본 이 티어. 자리를 지정하지 않은 티어도 필요량과 들어가는 수를 계산한다. */
	private TierMatch matchOf(Tier tier, CardSnapshot card) {
		GpuModel model = card.gpu().getModel();
		int needMib = SlotMath.needMib(tier.getUsableMib(), model.getLossMib(), model.getMarginMib());
		int poolMib = card.gpu().getPoolMib();
		return new TierMatch(card.plan().lineOf(tier.getId()).map(CardPlan.Line::slots).orElse(0),
				card.plan().lineOf(tier.getId()).map(CardPlan.Line::used).orElse(0), needMib,
				SlotMath.pct(needMib, poolMib),
				SlotMath.maxSlots(poolMib, needMib, properties.tier().smallerToleranceMib()));
	}

	/** 요율은 항상 소수 둘째 자리로 맞춘다(반올림) */
	private static BigDecimal scaled(BigDecimal creditPerHour) {
		return creditPerHour.setScale(2, RoundingMode.HALF_UP);
	}
}
