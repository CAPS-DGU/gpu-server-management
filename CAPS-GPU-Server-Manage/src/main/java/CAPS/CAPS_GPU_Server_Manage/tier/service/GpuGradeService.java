package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;
import CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuModelRepository;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuRepository;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeService;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardPlan;
import CAPS.CAPS_GPU_Server_Manage.node.dto.CardSnapshot;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuGradeDtos.GradeRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuGradeDtos.GradeResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuGradeDtos.ModelRow;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.GpuGradeRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 그래픽카드 등급과 카드 모델의 등급(관리자) */
@Slf4j
@Service
@RequiredArgsConstructor
public class GpuGradeService {

	private final GpuGradeRepository gradeRepository;
	private final GpuModelRepository modelRepository;
	private final GpuRepository gpuRepository;
	private final TierRepository tierRepository;
	private final NodeService nodeService;

	@Transactional(readOnly = true)
	public List<GradeResponse> list() {
		List<GpuModel> models = modelRepository.findAll();
		return gradeRepository.findAllByOrderByRankAscNameAsc().stream()
				.map(g -> new GradeResponse(g.getId(), g.getName(), g.getRank(), g.getNote(),
						models.stream().filter(m -> m.getGrade() != null && m.getGrade().getId().equals(g.getId()))
								.map(GpuModel::getName).sorted().toList(),
						gradeRepository.findTierNamesUsing(g.getId())))
				.toList();
	}

	@Transactional
	public GradeResponse create(GradeRequest request) {
		String name = request.name().strip();
		if (gradeRepository.existsByName(name)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 이름의 등급이 있습니다.");
		}
		GpuGrade g = gradeRepository.save(GpuGrade.of(name, request.rank(), blank(request.note())));
		log.info("등급 만듦 gradeId={} name={} rank={}", g.getId(), g.getName(), g.getRank());
		return new GradeResponse(g.getId(), g.getName(), g.getRank(), g.getNote(), List.of(), List.of());
	}

	@Transactional
	public void update(Long gradeId, GradeRequest request) {
		GpuGrade g = find(gradeId);
		String name = request.name().strip();
		if (gradeRepository.existsByNameAndIdNot(name, gradeId)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 이름의 등급이 있습니다.");
		}
		g.change(name, request.rank(), blank(request.note()));
	}

	/** 크기가 쓰는 등급은 지우지 않는다(지우면 그 크기가 어느 카드에나 놓이게 될 수 있다) */
	@Transactional
	public void delete(Long gradeId) {
		GpuGrade g = find(gradeId);
		List<String> sizes = gradeRepository.findTierNamesUsing(gradeId);
		if (!sizes.isEmpty()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "이 등급을 쓰는 크기가 있습니다: " + String.join(", ", sizes)
					+ ". 크기에서 이 등급을 먼저 빼 주세요.");
		}
		modelRepository.findAll().stream().filter(m -> m.getGrade() != null && m.getGrade().getId().equals(gradeId))
				.forEach(m -> m.changeGrade(null));
		gradeRepository.delete(g);
		log.info("등급 삭제 gradeId={}", gradeId);
	}

	@Transactional(readOnly = true)
	public List<ModelRow> models() {
		Map<Long, Long> cards = gpuRepository.findAll().stream()
				.collect(Collectors.groupingBy(gpu -> gpu.getModel().getId(), Collectors.counting()));
		return modelRepository.findAll().stream()
				.sorted(Comparator.comparing(GpuModel::getName))
				.map(m -> {
					GpuModelRef ref = GpuModelRef.from(m);
					return new ModelRow(m.getId(), m.getName(), m.getVramMib(), m.getLossMib(), m.getMarginMib(), ref.grade(),
							cards.getOrDefault(m.getId(), 0L));
				})
				.toList();
	}

	/**
	 * 카드 모델의 등급을 바꾼다. 이 모델의 카드에 새 등급에서 둘 수 없는 크기의 자리가 있으면 바꾸지 않는다(409).
	 * 그 자리를 먼저 지우거나 크기에 새 등급을 더해야 한다.
	 */
	@Transactional
	public void changeModelGrade(Long modelId, Long gradeId) {
		GpuModel model = modelRepository.findById(modelId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "카드 모델을 찾을 수 없습니다."));
		GpuGrade grade = gradeId == null ? null : find(gradeId);
		List<Long> gpuIds = gpuRepository.findAll().stream().filter(gpu -> gpu.getModel().getId().equals(modelId))
				.map(Gpu::getId).toList();
		List<String> conflicts = new ArrayList<>();
		for (CardSnapshot card : nodeService.lockCards(gpuIds)) {
			for (CardPlan.Line line : card.plan().lines()) {
				Tier tier = tierRepository.findById(line.tierId()).orElseThrow();
				if (!tier.allowsGrade(grade)) {
					conflicts.add("%s의 %s".formatted(card.label(), tier.getName()));
				}
			}
		}
		if (!conflicts.isEmpty()) {
			throw new ApiException(ErrorCode.GPU_GRADE_NOT_ALLOWED, "새 등급에 둘 수 없는 크기의 자리가 있습니다: "
					+ String.join(", ", conflicts) + ". 자리를 먼저 지우거나 크기에 이 등급을 더해 주세요.");
		}
		model.changeGrade(grade);
		log.info("카드 모델 등급 modelId={} gradeId={}", modelId, gradeId);
	}

	private GpuGrade find(Long gradeId) {
		return gradeRepository.findById(gradeId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "등급을 찾을 수 없습니다."));
	}

	private static String blank(String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}
}
