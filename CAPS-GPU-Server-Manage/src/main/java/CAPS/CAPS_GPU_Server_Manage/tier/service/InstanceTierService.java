package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;
import CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuModelRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.AdminTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.InstanceTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.InstanceTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.ModelRow;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.TierModel;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.GpuGradeRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 인스턴스 티어(관리자): 티어의 이름, 순위, 설명, 요율, 제공 여부, 카드 모델 이름 규칙과 카드 모델의 티어.
 * 이름과 요율을 바꾸면 선택지의 이름과 요율이 따라 바뀐다. 규칙을 바꾸면 관리자가 직접 정하지 않은 모델의 티어를 다시 정한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceTierService {

	private final GpuGradeRepository gradeRepository;
	private final GpuModelRepository modelRepository;
	private final TierRepository tierRepository;
	private final TierService tierService;
	private final PlacementService placementService;

	@Transactional(readOnly = true)
	public List<InstanceTierResponse> list() {
		List<GpuModel> models = modelRepository.findAll();
		List<CardUse> cards = placementService.cards(null);
		Map<Long, Long> cardsByModel = cards.stream()
				.collect(Collectors.groupingBy(card -> card.gpu().getModel().getId(), Collectors.counting()));
		List<AdminTierResponse> options = tierService.responses(tierRepository.findAllOptions());
		return gradeRepository.findAllByOrderByRankAscNameAsc().stream()
				.map(g -> new InstanceTierResponse(g.getId(), g.getName(), g.getRank(), g.getNote(), g.getCreditPerGibHour(),
						g.isOffered(), g.getModelRules(),
						models.stream().filter(m -> m.getGrade() != null && m.getGrade().getId().equals(g.getId()))
								.sorted(Comparator.comparingInt(GpuModel::nominalGib).thenComparing(GpuModel::getName))
								.map(m -> new TierModel(m.getId(), m.getName(), m.nominalGib(), m.isGradeManual(),
										cardsByModel.getOrDefault(m.getId(), 0L)))
								.toList(),
						options.stream().filter(o -> g.getId().equals(o.gradeId())).toList(),
						(int) cards.stream().filter(c -> c.grade() != null && c.grade().getId().equals(g.getId())).count(),
						(int) cards.stream().filter(c -> c.grade() != null && c.grade().getId().equals(g.getId()))
								.filter(CardUse::inService).count()))
				.toList();
	}

	@Transactional
	public InstanceTierResponse create(InstanceTierRequest request) {
		String name = request.name().strip();
		if (gradeRepository.existsByName(name)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 이름의 티어가 있습니다.");
		}
		GpuGrade g = gradeRepository.save(GpuGrade.of(name, request.rank(), blank(request.description()),
				rate(request.creditPerGibHour()), request.offered() == null || request.offered(), request.modelRules()));
		applyRules();
		log.info("티어 만듦 gradeId={} name={} rank={}", g.getId(), g.getName(), g.getRank());
		return find(list(), g.getId());
	}

	@Transactional
	public InstanceTierResponse update(Long gradeId, InstanceTierRequest request) {
		GpuGrade g = grade(gradeId);
		String name = request.name().strip();
		if (gradeRepository.existsByNameAndIdNot(name, gradeId)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 이름의 티어가 있습니다.");
		}
		g.change(name, request.rank(), blank(request.description()), rate(request.creditPerGibHour()),
				request.offered() == null ? g.isOffered() : request.offered(), request.modelRules());
		gradeRepository.flush();
		tierRepository.findAllOptions().stream().filter(o -> o.getGrade().getId().equals(gradeId)).forEach(Tier::followGrade);
		tierRepository.flush();
		applyRules();
		log.info("티어 수정 gradeId={} name={} rank={} offered={}", gradeId, g.getName(), g.getRank(), g.isOffered());
		return find(list(), gradeId);
	}

	/** 선택지가 있는 티어는 지우지 않는다(409). 이 티어의 모델은 규칙을 다시 따른다 */
	@Transactional
	public void delete(Long gradeId) {
		GpuGrade g = grade(gradeId);
		if (gradeRepository.countOptions(gradeId) > 0) {
			throw new ApiException(ErrorCode.INSTANCE_TIER_IN_USE);
		}
		modelRepository.findAll().stream().filter(m -> m.getGrade() != null && m.getGrade().getId().equals(gradeId))
				.forEach(m -> {
					m.followRules();
					m.applyRule(null);
				});
		gradeRepository.delete(g);
		gradeRepository.flush();
		applyRules();
		log.info("티어 삭제 gradeId={}", gradeId);
	}

	@Transactional(readOnly = true)
	public List<ModelRow> models() {
		Map<Long, Long> cards = placementService.cards(null).stream()
				.collect(Collectors.groupingBy(card -> card.gpu().getModel().getId(), Collectors.counting()));
		List<GpuGrade> grades = gradeRepository.findAllByOrderByRankAscNameAsc();
		return modelRepository.findAll().stream()
				.sorted(Comparator.comparing(GpuModel::getName))
				.map(m -> new ModelRow(m.getId(), m.getName(), m.getVramMib(), m.nominalGib(), m.getLossMib(),
						m.getMarginMib(), GpuModelRef.from(m).grade(), m.isGradeManual(),
						ruleGrade(grades, m.getName()).map(g -> new GpuModelRef.GradeRef(g.getId(), g.getName(), g.getRank()))
								.orElse(null),
						cards.getOrDefault(m.getId(), 0L)))
				.toList();
	}

	/**
	 * 카드 모델의 티어를 바꾼다. auto이면 이름 규칙을 따르고, 아니면 gradeId(null이면 티어 없음)로 정한다.
	 * 실행 중인 인스턴스는 그대로 두고, 새로 배치할 때부터 새 티어를 따른다.
	 */
	@Transactional
	public void changeModelTier(Long modelId, Long gradeId, boolean auto) {
		GpuModel model = modelRepository.findById(modelId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "카드 모델을 찾을 수 없습니다."));
		if (auto) {
			model.followRules();
			model.applyRule(ruleGrade(gradeRepository.findAllByOrderByRankAscNameAsc(), model.getName()).orElse(null));
		} else {
			model.assignGrade(gradeId == null ? null : grade(gradeId));
		}
		log.info("카드 모델 티어 modelId={} gradeId={} auto={}", modelId,
				model.getGrade() == null ? null : model.getGrade().getId(), auto);
	}

	/** 새 카드 모델의 티어를 이름 규칙으로 정한다(측정 보고가 모델을 만들 때) */
	@Transactional
	public void applyRule(GpuModel model) {
		model.applyRule(ruleGrade(gradeRepository.findAllByOrderByRankAscNameAsc(), model.getName()).orElse(null));
	}

	/** 직접 정하지 않은 모든 모델의 티어를 규칙으로 다시 정한다 */
	private void applyRules() {
		List<GpuGrade> grades = gradeRepository.findAllByOrderByRankAscNameAsc();
		modelRepository.findAll().forEach(m -> m.applyRule(ruleGrade(grades, m.getName()).orElse(null)));
	}

	/** 순위가 낮은 티어의 규칙부터 맞춰 본다 */
	static Optional<GpuGrade> ruleGrade(List<GpuGrade> grades, String modelName) {
		return grades.stream().filter(g -> g.matches(modelName)).findFirst();
	}

	private GpuGrade grade(Long gradeId) {
		return gradeRepository.findById(gradeId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "티어를 찾을 수 없습니다."));
	}

	private static InstanceTierResponse find(List<InstanceTierResponse> all, Long id) {
		return all.stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
	}

	private static BigDecimal rate(BigDecimal value) {
		return value.setScale(3, RoundingMode.HALF_UP);
	}

	private static String blank(String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}
}
