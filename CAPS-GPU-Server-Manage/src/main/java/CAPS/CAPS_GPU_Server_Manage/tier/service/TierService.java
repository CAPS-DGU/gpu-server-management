package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierKind;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.AdminTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.CreateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierCard;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.OptionState;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierCard;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierListResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.UpdateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.GpuGradeRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * VRAM 선택지(Tier): 사용자의 생성 화면 목록, 관리자의 목록, 추가, 수정, 삭제.
 * 가용 크기, 요율, 디스크 할당량은 인스턴스를 만들 때 인스턴스에 기록한다. 선택지를 바꿔도 이미 기록된 값은 바뀌지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TierService {

	/** 카드를 나눠 쓰는 선택지를 추가할 때 실행 시간 제한을 보내지 않으면 넣는 값(시간) */
	static final int DEFAULT_SLICE_LIMIT_HOURS = 4;

	private final TierRepository tierRepository;
	private final GpuGradeRepository gradeRepository;
	private final PlacementService placementService;

	/**
	 * 생성 화면: 인스턴스 티어마다 켜진 선택지와 지금 상태. 수강생에게는 실습 선택지가 있는 티어와 그 선택지만 보인다.
	 * 지금 만들 수 없는 티어와 선택지도 숨기지 않는다(화면에서 흐리게 표시한다).
	 */
	@Transactional(readOnly = true)
	public TierListResponse listForUser(Role role) {
		boolean student = role == Role.STUDENT;
		List<Tier> all = tierRepository.findAllOptions();
		Map<Long, Integer> bands = PlacementService.upperBands(all);
		List<CardUse> cards = placementService.cards(null);
		List<InstanceTierCard> tiers = new ArrayList<>();
		for (GpuGrade grade : gradeRepository.findAllByOrderByRankAscNameAsc()) {
			List<TierCard> options = all.stream()
					.filter(option -> option.getGrade().getId().equals(grade.getId()) && option.isEnabled())
					.filter(option -> !student || option.isPractice())
					.map(option -> card(option, PlacementService.view(option, bands.get(option.getId()), cards)))
					.toList();
			if (options.isEmpty()) {
				continue;
			}
			tiers.add(new InstanceTierCard(grade.getId(), grade.getName(), grade.getRank(), grade.getNote(),
					grade.getCreditPerGibHour(), bestState(options), options));
		}
		// 수강생에게는 지금 만들 수 있는 첫 실습 선택지를 미리 골라 준다. 그 밖에는 화면이 고른다
		Long defaultTierId = !student ? null
				: tiers.stream().flatMap(tier -> tier.options().stream())
						.filter(option -> option.state() == OptionState.AVAILABLE)
						.map(TierCard::id).findFirst().orElse(null);
		return new TierListResponse(defaultTierId, tiers);
	}

	private static TierCard card(Tier option, PlacementService.OptionView view) {
		return new TierCard(option.getId(), option.getName(), option.getColor(), option.getKind(), option.getVramGib(),
				option.getCardCount(), option.getUsableMib(), option.getDiskQuotaGb(), option.getCreditPerHour(),
				option.isPractice(), view.state(), view.room(), view.hint(), option.getRunTimeLimitHours());
	}

	private static OptionState bestState(List<TierCard> options) {
		if (options.stream().anyMatch(option -> option.state() == OptionState.AVAILABLE)) {
			return OptionState.AVAILABLE;
		}
		if (options.stream().anyMatch(option -> option.state() == OptionState.FULL)) {
			return OptionState.FULL;
		}
		return options.stream().anyMatch(option -> option.state() == OptionState.MAINTENANCE) ? OptionState.MAINTENANCE
				: OptionState.UNAVAILABLE;
	}

	/** 인스턴스를 만들 때 선택한 선택지를 조회한다. 고를 수 있는 선택지인지는 호출하는 쪽에서 확인한다. */
	@Transactional(readOnly = true)
	public Optional<Tier> findById(Long tierId) {
		return tierRepository.findById(tierId);
	}

	/** 지금 이 선택지를 받을 카드가 있는지(인스턴스를 만들 때 미리 확인한다. 실제 배치는 Runner의 배치 보고를 백엔드가 다시 확인한다) */
	@Transactional(readOnly = true)
	public boolean hasRoom(Tier option) {
		return PlacementService.best(option, placementService.upperBands().get(option.getId()),
				placementService.cards(null)).isPresent();
	}

	/** 지금 받지 못하는 까닭이 서버 점검인지: 받을 서버가 모두 업데이트 중이거나 점검 모드이거나 보고가 끊겼다 */
	@Transactional(readOnly = true)
	public boolean inMaintenance(Tier option) {
		return PlacementService.view(option, placementService.upperBands().get(option.getId()),
				placementService.cards(null)).state() == OptionState.MAINTENANCE;
	}

	/** 관리자용 목록: 이전 크기를 포함한 모든 선택지(꺼진 것 포함) */
	@Transactional(readOnly = true)
	public List<AdminTierResponse> listAll() {
		return responses(tierRepository.findAllInListOrder(false, false));
	}

	/** 선택지를 관리자 응답으로 바꾼다. 카드와 인스턴스 수는 한 번씩만 조회한다 */
	@Transactional(readOnly = true)
	public List<AdminTierResponse> responses(List<Tier> options) {
		Map<Long, Integer> bands = PlacementService.upperBands(tierRepository.findAllOptions());
		List<CardUse> cards = placementService.cards(null);
		Map<Long, Long> active = tierRepository.countActiveInstancesByTier();
		Set<Long> used = tierRepository.findUsedTierIds();
		return options.stream().map(option -> {
			PlacementService.OptionView view = option.getGrade() == null
					? new PlacementService.OptionView(OptionState.UNAVAILABLE, 0, null)
					: PlacementService.view(option, bands.get(option.getId()), cards);
			return AdminTierResponse.of(option, active.getOrDefault(option.getId(), 0L), used.contains(option.getId()),
					view.room(), view.state(), view.hint());
		}).toList();
	}

	/** 요청의 실행 시간 제한: 0은 제한 없음(null) */
	private static Integer limitOf(int hours) {
		return hours <= 0 ? null : hours;
	}

	/** 선택지를 추가한다. 이름과 요율은 티어에서 정한다. 같은 이름의 선택지가 있으면 409 */
	@Transactional
	public AdminTierResponse create(Long adminId, CreateTierRequest request) {
		GpuGrade grade = gradeRepository.findById(request.gradeId())
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "티어를 찾을 수 없습니다."));
		int cards = request.kind() == TierKind.SLICE || request.cardCount() == null ? 1 : request.cardCount();
		Tier option = Tier.option(grade, request.kind(), request.vramGib(), cards, request.diskQuotaGb(),
				request.computeMode() == null ? ComputeMode.UNLIMITED : request.computeMode(),
				Boolean.TRUE.equals(request.practice()), request.enabled() == null || request.enabled());
		option.changeRunTimeLimitHours(request.runTimeLimitHours() == null
				? (request.kind() == TierKind.SLICE ? DEFAULT_SLICE_LIMIT_HOURS : null) : limitOf(request.runTimeLimitHours()));
		if (tierRepository.existsByName(option.getName())) {
			throw new ApiException(ErrorCode.TIER_NAME_DUPLICATED, "같은 선택지가 이미 있습니다: " + option.getName());
		}
		saveUniqueName(option);
		log.info("선택지 추가 tierId={} gradeId={} kind={} vramGib={} cards={} adminId={}", option.getId(), grade.getId(),
				option.getKind(), option.getVramGib(), option.getCardCount(), adminId);
		return responses(List.of(option)).get(0);
	}

	/** 보낸 필드만 바꾼다 */
	@Transactional
	public AdminTierResponse update(Long adminId, Long tierId, UpdateTierRequest request) {
		Tier option = tierRepository.findWithLockById(tierId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "선택지를 찾을 수 없습니다."));
		List<String> changed = new ArrayList<>();
		if (request.diskQuotaGb() != null && request.diskQuotaGb() != option.getDiskQuotaGb()) {
			option.changeDiskQuotaGb(request.diskQuotaGb());
			changed.add("diskQuotaGb");
		}
		if (request.runTimeLimitHours() != null
				&& !java.util.Objects.equals(limitOf(request.runTimeLimitHours()), option.getRunTimeLimitHours())) {
			option.changeRunTimeLimitHours(limitOf(request.runTimeLimitHours()));
			changed.add("runTimeLimitHours");
		}
		if (request.computeMode() != null && request.computeMode() != option.getComputeMode()) {
			option.changeComputeMode(request.computeMode());
			changed.add("computeMode");
		}
		if (request.practice() != null && request.practice() != option.isPractice()) {
			option.changePractice(request.practice());
			changed.add("practice");
		}
		if (request.enabled() != null && request.enabled() != option.isEnabled()) {
			if (request.enabled() && option.getGrade() == null) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "티어가 없는 이전 크기는 다시 켤 수 없습니다.");
			}
			option.changeEnabled(request.enabled());
			changed.add("enabled");
		}
		if (!changed.isEmpty()) {
			tierRepository.saveAndFlush(option);
			log.info("선택지 수정 tierId={} changed={} adminId={}", tierId, changed, adminId);
		}
		return responses(List.of(option)).get(0);
	}

	/** 인스턴스가 쓴 적이 없는 선택지만 지운다(쓴 선택지는 기록에 남아야 하므로 끈다) */
	@Transactional
	public void delete(Long adminId, Long tierId) {
		Tier option = tierRepository.findWithLockById(tierId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "선택지를 찾을 수 없습니다."));
		if (tierRepository.findUsedTierIds().contains(tierId)) {
			throw new ApiException(ErrorCode.TIER_IN_USE);
		}
		tierRepository.delete(option);
		log.info("선택지 삭제 tierId={} name={} adminId={}", tierId, option.getName(), adminId);
	}

	/** 바로 DB에 저장한다. 중복 확인을 통과한 뒤에 다른 요청이 같은 이름을 먼저 저장했으면 이름 중복 오류(409)로 바꿔 던진다. */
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
}
