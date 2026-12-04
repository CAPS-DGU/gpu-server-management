package CAPS.CAPS_GPU_Server_Manage.node.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabService;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeCapacity;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeGpu;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeResponse;
import CAPS.CAPS_GPU_Server_Manage.node.dto.RegisterNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.dto.UpdateNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuRepository;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.service.PlacementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 장비: 목록, 등록, 수정, 재측정 접수, 운영 시작, 비우기와 해제, 삭제.
 * 장비 행은 서버의 연결 보고가, 카드 행은 측정 보고가 만든다(RunnerReportService의 connect와 reportCalibration). 여기서는 만들지 않는다.
 * 카드를 쓰고 있는 양과 선택지마다 더 놓을 수 있는 수는 배치(PlacementService)로 구한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NodeService {

	/** 보고가 끊기면 목록에서 등록 대기 장비 다음 순서가 되는 상태. 측정 중과 측정 실패는 포함하지 않는다 */
	private static final List<NodeStatus> WATCHED = List.of(NodeStatus.READY, NodeStatus.ACTIVE, NodeStatus.DRAINING);

	private final NodeRepository nodeRepository;
	private final GpuRepository gpuRepository;
	private final LabService labService;
	private final AppProperties properties;
	private final PlacementService placementService;
	private final TierRepository tierRepository;

	/** 장비 목록. 등록 대기 장비, 보고가 끊긴 장비(운영 전, 운영 중, 비우는 중만), 그 밖의 장비 순서이고 각 그룹 안에서는 이름순이다. */
	@Transactional(readOnly = true)
	public List<NodeResponse> list() {
		Instant now = Instant.now();
		Map<Long, List<CardUse>> cards = placementService.cards(null).stream()
				.collect(Collectors.groupingBy(card -> card.gpu().getNode().getId()));
		Map<Long, Long> activeInstances = nodeRepository.countActiveInstancesByNode();
		List<Tier> options = enabledOptions();
		Map<Long, Integer> bands = PlacementService.upperBands(options);
		return nodeRepository.findAllWithLab().stream()
				.sorted(Comparator.comparingInt((Node node) -> listGroup(node, now)).thenComparing(Node::getName))
				.map(node -> toResponse(node, cards.getOrDefault(node.getId(), List.of()),
						activeInstances.getOrDefault(node.getId(), 0L), now, options, bands))
				.toList();
	}

	/** 등록 대기 장비의 이름과 소유 연구실을 정한다. 장비는 측정 중(PENDING)이 되고 Runner의 측정을 기다린다. */
	@Transactional
	public NodeResponse register(Long adminId, Long nodeId, RegisterNodeRequest request) {
		Node node = lock(nodeId);
		node.requireCan(NodeStatus.Action.REGISTER);
		Lab lab = request.labId() == null ? null : labService.getById(request.labId());
		String name = request.name().strip();
		requireUniqueName(name, nodeId);
		node.register(name, lab, Instant.now());
		saveUniqueName(node);
		log.info("장비 등록 nodeId={} labId={} adminId={}", nodeId, idOf(lab), adminId);
		return toResponse(node);
	}

	/** 보낸 필드만 바꾼다. 주소는 서버가 알려 준 값이라 수정하지 않고, 등록 대기 장비는 수정할 수 없다. */
	@Transactional
	public NodeResponse update(Long adminId, Long nodeId, UpdateNodeRequest request) {
		Node node = lock(nodeId);
		node.requireCan(NodeStatus.Action.UPDATE);
		// 없는 연구실이면 아무것도 바꾸지 않고 404 예외를 던진다
		Lab lab = request.changesLab() && request.getLabId() != null ? labService.getById(request.getLabId()) : null;

		// 실제로 달라진 필드만 수정하고, 무엇이 바뀌었는지 로그에 남긴다
		List<String> changed = new ArrayList<>();
		String name = request.getName() == null ? null : request.getName().strip();
		if (name != null && !name.equals(node.getName())) {
			requireUniqueName(name, nodeId);
			node.rename(name);
			changed.add("name");
		}
		if (request.changesLab() && !Objects.equals(idOf(lab), idOf(node.getLab()))) {
			node.changeLab(lab);
			changed.add("lab");
		}
		if (request.getMaxInstances() != null && !request.getMaxInstances().equals(node.getMaxInstances())) {
			node.changeMaxInstances(request.getMaxInstances());
			changed.add("maxInstances");
		}
		if (changed.contains("name")) {
			saveUniqueName(node);
		}
		if (!changed.isEmpty()) {
			log.info("장비 수정 nodeId={} changed={} labId={} maxInstances={} adminId={}", nodeId, changed,
					idOf(node.getLab()), node.getMaxInstances(), adminId);
		}
		return toResponse(node);
	}

	/**
	 * 재측정 요청을 접수한다. 측정은 GPU가 비어 있어야 하므로 활성 인스턴스가 있으면 거절한다.
	 * 끝나면 운영 전(READY)이 되므로 운영 시작을 다시 눌러야 한다. 카드에 지정한 자리는 그대로다.
	 */
	@Transactional
	public NodeResponse calibrate(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.requireCan(NodeStatus.Action.CALIBRATE);
		if (nodeRepository.countActiveInstancesByNode().getOrDefault(nodeId, 0L) > 0) {
			throw new ApiException(ErrorCode.NODE_NOT_EMPTY);
		}
		node.apply(NodeStatus.Action.CALIBRATE);
		log.info("장비 재측정 접수 nodeId={} adminId={}", nodeId, adminId);
		return toResponse(node);
	}

	/**
	 * 운영을 시작한다. 이때부터 이 장비의 카드에 인스턴스가 배치된다.
	 * 인스턴스 티어에 든 카드가 한 장 이상 있고, 장비가 온라인이어야 한다.
	 */
	@Transactional
	public NodeResponse open(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.requireCan(NodeStatus.Action.OPEN);
		Instant now = Instant.now();
		List<Gpu> gpus = gpuRepository.findAllWithNodeAndModel(nodeId);

		// 만족하지 않는 조건을 모두 메시지에 담는다
		List<String> reasons = new ArrayList<>();
		if (gpus.stream().allMatch(gpu -> gpu.getModel().getGrade() == null)) {
			reasons.add("인스턴스 티어에 든 그래픽카드가 없습니다. 인스턴스 티어 화면에서 카드 모델의 티어를 정해 주세요.");
		}
		if (!isOnline(node, now)) {
			reasons.add("장비의 보고가 끊겨 있습니다.");
		}
		if (!reasons.isEmpty()) {
			throw new ApiException(ErrorCode.NODE_NOT_READY, String.join(" ", reasons));
		}
		node.apply(NodeStatus.Action.OPEN);
		log.info("장비 운영 시작 nodeId={} adminId={}", nodeId, adminId);
		return toResponse(node);
	}

	/** 이 장비에 새 인스턴스가 배치되지 않게 한다. 실행 중인 인스턴스는 그대로 둔다. */
	@Transactional
	public NodeResponse drain(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.apply(NodeStatus.Action.DRAIN);
		log.info("장비 비우기 nodeId={} adminId={}", nodeId, adminId);
		return toResponse(node);
	}

	/** 실패한 자동 업데이트를 확인하고 해제한다. 장비가 다시 인스턴스를 받는다. */
	@Transactional
	public NodeResponse clearUpdateFailure(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.clearUpdateFailure(Instant.now());
		log.info("자동 업데이트 실패 해제 nodeId={} adminId={}", nodeId, adminId);
		return toResponse(node);
	}

	@Transactional
	public NodeResponse resume(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.apply(NodeStatus.Action.RESUME);
		log.info("장비 비우기 해제 nodeId={} adminId={}", nodeId, adminId);
		return toResponse(node);
	}

	/**
	 * 장비별 토큰을 무효로 한다. 이전 토큰으로 오는 Runner의 보고는 401이 되고, Runner가 다음에 연결 보고를 보내면 새 토큰을 받는다.
	 * Runner가 토큰을 잃었거나(설치를 다시 했을 때) 토큰이 샜을 때 쓴다. 실행 중인 인스턴스는 건드리지 않는다.
	 */
	@Transactional
	public NodeResponse revokeToken(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.revokeToken();
		log.info("장비 토큰 초기화 nodeId={} adminId={}", nodeId, adminId);
		return toResponse(node);
	}

	/**
	 * 장비를 삭제한다. 카드를 먼저 삭제하고(카드에 지정한 자리는 DB가 함께 삭제한다) 장비를 삭제한다.
	 * 이 장비의 카드에 배치된 적이 있는 인스턴스가 하나라도 있으면(끝난 인스턴스 포함) 외래 키 제약 때문에 삭제가 실패하고, 그때는 409 NODE_IN_USE를 반환한다.
	 * 등록 대기 장비는 카드도 인스턴스도 없어 항상 삭제할 수 있다. 삭제된 장비의 이벤트는 남고 장비 컬럼만 비워진다.
	 */
	@Transactional
	public void delete(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		NodeStatus status = node.getStatus();
		try {
			gpuRepository.deleteByNodeId(nodeId);
			nodeRepository.delete(node);
			// 바로 DB에 보내, 삭제가 실패하면 여기서 알 수 있게 한다
			nodeRepository.flush();
		} catch (DataIntegrityViolationException e) {
			if (DbConstraints.isForeignKeyViolation(e)) {
				throw new ApiException(ErrorCode.NODE_IN_USE);
			}
			throw e;
		}
		log.info("장비 삭제 nodeId={} status={} adminId={}", nodeId, status, adminId);
	}

	// ── 내부 ──

	private Node lock(Long nodeId) {
		return nodeRepository.findWithLockById(nodeId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "장비를 찾을 수 없습니다."));
	}


	private void requireUniqueName(String name, Long nodeId) {
		if (nodeRepository.existsByNameAndIdNot(name, nodeId)) {
			throw new ApiException(ErrorCode.NODE_NAME_DUPLICATED);
		}
	}

	/** 바로 DB에 저장한다. 중복 확인을 통과한 뒤에 다른 요청이 같은 이름을 먼저 저장했으면 여기서 유니크 제약 위반이 발생하고, 이름 중복 오류(409)로 바꿔 던진다. */
	private void saveUniqueName(Node node) {
		try {
			nodeRepository.saveAndFlush(node);
		} catch (DataIntegrityViolationException e) {
			if (DbConstraints.isUniqueViolation(e)) {
				throw new ApiException(ErrorCode.NODE_NAME_DUPLICATED);
			}
			throw e;
		}
	}

	private boolean isOnline(Node node, Instant now) {
		return node.isOnline(now, properties.node().offlineSeconds());
	}

	/** 목록의 그룹: 등록 대기(0), WATCHED 상태에서 보고가 끊긴 장비(1), 그 밖(2) */
	private int listGroup(Node node, Instant now) {
		if (node.getStatus() == NodeStatus.DISCOVERED) {
			return 0;
		}
		return WATCHED.contains(node.getStatus()) && !isOnline(node, now) ? 1 : 2;
	}

	private long activeInstancesOf(Long nodeId) {
		return nodeRepository.countActiveInstancesByNode().getOrDefault(nodeId, 0L);
	}

	private List<Tier> enabledOptions() {
		return tierRepository.findAllOptions().stream().filter(Tier::isEnabled).toList();
	}

	private NodeResponse toResponse(Node node) {
		Instant now = Instant.now();
		List<Tier> options = enabledOptions();
		return toResponse(node, placementService.cards(node.getId()), activeInstancesOf(node.getId()), now, options,
				PlacementService.upperBands(options));
	}

	/** capacity에는 이 장비의 카드가 든 티어의 켜진 선택지마다 사용 중인 수와 지금 더 놓을 수 있는 수를 담는다 */
	private NodeResponse toResponse(Node node, List<CardUse> cards, long activeInstances, Instant now, List<Tier> options,
			Map<Long, Integer> bands) {
		List<NodeGpu> gpus = cards.stream()
				.sorted(Comparator.comparingInt(card -> card.gpu().getDeviceIndex()))
				.map(NodeGpu::from)
				.toList();
		List<NodeCapacity> capacity = options.stream()
				.filter(option -> cards.stream().anyMatch(card -> option.allowsGrade(card.grade())))
				.map(option -> {
					int used = (int) cards.stream().flatMap(card -> card.occupants().stream())
							.filter(o -> o.tierId().equals(option.getId())).map(CardUse.Occupant::instanceId).distinct().count();
					int room = PlacementService.room(option, bands.get(option.getId()), cards);
					return new NodeCapacity(option.getId(), option.getName(), option.getColor(), used + room, used, room);
				})
				.toList();
		return NodeResponse.of(node, isOnline(node, now), activeInstances, gpus, capacity);
	}

	private static Long idOf(Lab lab) {
		return lab == null ? null : lab.getId();
	}
}
