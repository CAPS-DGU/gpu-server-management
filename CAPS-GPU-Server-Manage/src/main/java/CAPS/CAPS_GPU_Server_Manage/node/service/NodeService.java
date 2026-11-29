package CAPS.CAPS_GPU_Server_Manage.node.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
import CAPS.CAPS_GPU_Server_Manage.node.dto.CardSnapshot;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeCapacity;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeGpu;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeResponse;
import CAPS.CAPS_GPU_Server_Manage.node.dto.RegisterNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.dto.UpdateNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuRepository;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardSeat;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierSeats;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 장비: 목록, 등록, 수정, 재측정 접수, 운영 시작, 비우기와 해제, 삭제. 그리고 카드 조회와 잠금.
 * 장비 행은 서버의 연결 보고가, 카드 행은 측정 보고가 만든다(RunnerReportService의 connect와 reportCalibration). 여기서는 만들지 않는다.
 * 카드에 지정한 자리는 tier 도메인이 수정한다. 이 Service는 tier의 Service를 호출하지 않고,
 * 자리를 조회할 때는 자기 Repository를, 계산할 때는 tier 도메인의 상태 없는 함수를 사용한다.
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

	/** 장비 목록. 등록 대기 장비, 보고가 끊긴 장비(운영 전, 운영 중, 비우는 중만), 그 밖의 장비 순서이고 각 그룹 안에서는 이름순이다. */
	@Transactional(readOnly = true)
	public List<NodeResponse> list() {
		Instant now = Instant.now();
		Map<Long, List<CardSnapshot>> cards = snapshots(gpuRepository.findAllWithNodeAndModel(null),
				nodeRepository.findCardSeats(null), now).stream()
				.collect(Collectors.groupingBy(card -> card.node().id()));
		Map<Long, Long> activeInstances = nodeRepository.countActiveInstancesByNode();
		return nodeRepository.findAllWithLab().stream()
				.sorted(Comparator.comparingInt((Node node) -> listGroup(node, now)).thenComparing(Node::getName))
				.map(node -> toResponse(node, cards.getOrDefault(node.getId(), List.of()),
						activeInstances.getOrDefault(node.getId(), 0L), now))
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
	 * 운영을 시작한다. 이때부터 사용자의 생성 화면에 자리가 표시되고 인스턴스가 배치된다.
	 * 자리를 지정한 카드가 한 장 이상 있고, 지정한 자리가 풀을 초과하는 카드가 없고, 장비가 온라인이어야 한다.
	 */
	@Transactional
	public NodeResponse open(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.requireCan(NodeStatus.Action.OPEN);
		Instant now = Instant.now();
		List<CardSnapshot> cards = snapshots(gpuRepository.findAllWithNodeAndModel(nodeId),
				nodeRepository.findCardSeats(nodeId), now);

		// 만족하지 않는 조건을 모두 메시지에 담는다
		List<String> reasons = new ArrayList<>();
		if (cards.stream().allMatch(card -> card.plan().isEmpty())) {
			reasons.add("자리를 지정한 그래픽카드가 없습니다. 카드에 티어를 지정해 주세요.");
		}
		int tolerance = properties.tier().smallerToleranceMib();
		List<String> overflowing = cards.stream()
				.filter(card -> !card.plan().fits(tolerance))
				.map(card -> "GPU %d(%,dMiB 초과)".formatted(card.gpu().getDeviceIndex(), card.plan().overflowMib()))
				.toList();
		if (!overflowing.isEmpty()) {
			// 다시 측정해 풀이 줄었을 때 발생한다
			reasons.add("지정한 자리가 들어가지 않는 그래픽카드가 있습니다: " + String.join(", ", overflowing)
					+ ". 해당 카드의 티어를 다시 지정해 주세요.");
		}
		if (!isOnline(node, now)) {
			reasons.add("장비의 보고가 끊겨 있습니다.");
		}
		if (!reasons.isEmpty()) {
			throw new ApiException(ErrorCode.NODE_NOT_READY, String.join(" ", reasons));
		}
		node.apply(NodeStatus.Action.OPEN);
		log.info("장비 운영 시작 nodeId={} adminId={}", nodeId, adminId);
		return toResponse(node, cards, activeInstancesOf(nodeId), now);
	}

	/** 이 장비에 새 인스턴스가 배치되지 않게 한다. 실행 중인 인스턴스는 그대로 둔다. */
	@Transactional
	public NodeResponse drain(Long adminId, Long nodeId) {
		Node node = lock(nodeId);
		node.apply(NodeStatus.Action.DRAIN);
		log.info("장비 비우기 nodeId={} adminId={}", nodeId, adminId);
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

	// ── 아래는 tier 도메인이 카드를 조회하고 잠글 때 호출한다 ──

	/** 카드와 카드를 나눈 결과를 함께 조회한다. 장비 이름순, 그 안에서는 카드 번호순이다. nodeId가 null이면 전체를 조회한다. */
	@Transactional(readOnly = true)
	public List<CardSnapshot> findCards(Long nodeId) {
		return snapshots(gpuRepository.findAllWithNodeAndModel(nodeId), nodeRepository.findCardSeats(nodeId),
				Instant.now());
	}

	@Transactional(readOnly = true)
	public CardSnapshot getCard(Long gpuId) {
		List<Gpu> gpus = gpuRepository.findWithNodeAndModelById(gpuId).map(List::of).orElseThrow(NodeService::noCard);
		return snapshots(gpus, nodeRepository.findCardSeatsByGpuIds(List.of(gpuId)), Instant.now()).get(0);
	}

	/**
	 * 카드의 자리를 바꿀 수 있는지 확인한다. 없는 카드면 404, 측정 중(PENDING)인 장비의 카드면 409 예외를 던진다.
	 * 장비 행을 잠그고 확인한다. 재측정 접수(calibrate)도 장비 행을 잠그므로, 이 확인과 자리 저장 사이에 장비가 측정 중으로 바뀌지 않는다.
	 * 카드를 잠그기 전에 호출한다(잠그는 순서는 장비, 카드다).
	 */
	@Transactional
	public void requireCardEditable(Long gpuId) {
		Long nodeId = gpuRepository.findNodeIdByGpuId(gpuId).orElseThrow(NodeService::noCard);
		if (lock(nodeId).getStatus() == NodeStatus.PENDING) {
			throw new ApiException(ErrorCode.INVALID_NODE_STATE, "측정 중인 장비의 그래픽카드는 자리를 바꿀 수 없습니다.");
		}
	}

	/** 카드 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 카드를 나누는 다른 요청은 기다린다. */
	@Transactional
	public CardSnapshot lockCard(Long gpuId) {
		return lockCards(List.of(gpuId)).get(0);
	}

	/**
	 * 여러 카드를 잠그고 조회한다. 하나라도 없으면 404 예외를 던진다. 결과는 카드 id순이다.
	 * 데드락을 피하려고 항상 id가 작은 행부터 잠근다(Repository가 보장한다).
	 */
	@Transactional
	public List<CardSnapshot> lockCards(Collection<Long> gpuIds) {
		Set<Long> ids = new HashSet<>(gpuIds);
		List<Gpu> gpus = gpuRepository.findAllWithLockByIds(ids);
		if (gpus.size() != ids.size()) {
			throw noCard();
		}
		return snapshots(gpus, nodeRepository.findCardSeatsByGpuIds(ids), Instant.now());
	}

	/**
	 * 사용자에게 열려 있는 자리. 온라인이고 운영 중(ACTIVE)인 장비마다, 쓸 수 있는 카드의 티어별 자리를 구한 것이다.
	 * 한 티어의 자리가 여러 장비에 있으면 장비마다 하나씩 나온다. 합산은 호출하는 쪽에서 한다.
	 */
	@Transactional(readOnly = true)
	public List<TierSeats> findOpenSeats() {
		Instant now = Instant.now();
		Map<Long, List<CardSnapshot>> open = snapshots(gpuRepository.findAllWithNodeAndModel(null),
				nodeRepository.findCardSeats(null), now).stream()
				.filter(card -> card.node().status() == NodeStatus.ACTIVE && card.node().online())
				// Runner가 배치에 쓸 수 없다고 알린 카드(Xid, 소유 연구실의 사용 등)의 자리는 열린 자리로 세지 않는다
				.filter(card -> card.gpu().isAvailable())
				.collect(Collectors.groupingBy(card -> card.node().id(), LinkedHashMap::new, Collectors.toList()));
		Map<Long, Long> activeInstances = nodeRepository.countActiveInstancesByNode();
		return open.entrySet().stream()
				.flatMap(entry -> seatsOf(entry.getValue().get(0).gpu().getNode(), entry.getValue(),
						activeInstances.getOrDefault(entry.getKey(), 0L)).stream())
				.toList();
	}

	// ── 내부 ──

	private Node lock(Long nodeId) {
		return nodeRepository.findWithLockById(nodeId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "장비를 찾을 수 없습니다."));
	}

	private static ApiException noCard() {
		return new ApiException(ErrorCode.NOT_FOUND, "그래픽카드를 찾을 수 없습니다.");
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

	/** seats를 카드별로 묶어 카드마다 CardSnapshot을 만든다. gpus의 순서를 유지한다. */
	private List<CardSnapshot> snapshots(List<Gpu> gpus, List<CardSeat> seats, Instant now) {
		Map<Long, List<CardSeat>> seatsByGpu = seats.stream().collect(Collectors.groupingBy(CardSeat::gpuId));
		Map<Long, Long> allocated = gpuRepository.sumAllocatedMibByGpu();
		return gpus.stream()
				.map(gpu -> CardSnapshot.of(gpu, isOnline(gpu.getNode(), now),
						seatsByGpu.getOrDefault(gpu.getId(), List.of()), allocated.getOrDefault(gpu.getId(), 0L)))
				.toList();
	}

	/** 장비 한 대의 티어별 자리. 카드별로 지정한 자리를 합산하고 장비의 동시 인스턴스 상한에 맞춰 자른다. */
	private static List<TierSeats> seatsOf(Node node, List<CardSnapshot> cards, long activeInstances) {
		List<CardSeat> seats = cards.stream().flatMap(card -> card.plan().seats().stream()).toList();
		return TierSeats.ofNode(node.getMaxInstances(), activeInstances, seats);
	}

	private NodeResponse toResponse(Node node) {
		Instant now = Instant.now();
		List<CardSnapshot> cards = snapshots(gpuRepository.findAllWithNodeAndModel(node.getId()),
				nodeRepository.findCardSeats(node.getId()), now);
		return toResponse(node, cards, activeInstancesOf(node.getId()), now);
	}

	private NodeResponse toResponse(Node node, List<CardSnapshot> cards, long activeInstances, Instant now) {
		List<NodeGpu> gpus = cards.stream()
				.sorted(Comparator.comparingInt(card -> card.gpu().getDeviceIndex()))
				.map(NodeGpu::from)
				.toList();
		// 자리(capacity) 필드에는 활성화된 티어만 포함한다
		List<NodeCapacity> capacity = seatsOf(node, cards, activeInstances).stream()
				.filter(TierSeats::tierEnabled)
				.map(NodeCapacity::from)
				.toList();
		return NodeResponse.of(node, isOnline(node, now), activeInstances, gpus, capacity);
	}

	private static Long idOf(Lab lab) {
		return lab == null ? null : lab.getId();
	}
}
