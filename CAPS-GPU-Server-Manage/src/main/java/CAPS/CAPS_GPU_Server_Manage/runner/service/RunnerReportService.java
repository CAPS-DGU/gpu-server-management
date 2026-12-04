package CAPS.CAPS_GPU_Server_Manage.runner.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.security.NodeTokens;
import CAPS.CAPS_GPU_Server_Manage.global.security.RunnerNode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.SystemOutcome;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuModelRepository;
import CAPS.CAPS_GPU_Server_Manage.node.repository.GpuRepository;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.CalibrationReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.ConnectReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.ConnectReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.Desired;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.HeartbeatReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReport;
import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.service.InstanceTierService;
import CAPS.CAPS_GPU_Server_Manage.tier.service.PlacementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;

/**
 * Runner와 GPU 서버가 보내는 보고: 인스턴스의 상태, 장비의 하트비트, 측정 결과, 서버의 연결.
 * 연결 보고는 공용 토큰으로, 나머지는 장비별 토큰으로 온다. 장비별 토큰으로 온 보고는 자기 장비와 자기 장비에 배치된 인스턴스만 반영한다.
 * 다른 장비의 인스턴스나 장비를 가리키면 없는 대상과 똑같이 404를 반환한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RunnerReportService {

	/** occurredAt이 서버 시각보다 이만큼 넘게 미래이면 서버 시각으로 바꾼다 */
	private static final Duration FUTURE_SLACK = Duration.ofMinutes(1);
	/** 여유분의 최솟값(MiB). Runner의 profile.MinMarginMiB와 같다 */
	private static final int MIN_MARGIN_MIB = 64;
	private static final int MAX_NAME = 50;
	private static final int MAX_MESSAGE = 500;
	private static final int MAX_REPORTED_GPUS = 200;

	private final NodeRepository nodeRepository;
	private final GpuRepository gpuRepository;
	private final GpuModelRepository gpuModelRepository;
	private final InstanceRepository instanceRepository;
	private final InstanceService instanceService;
	private final PlacementService placementService;
	private final InstanceTierService instanceTierService;
	private final EventService eventService;
	private final HomeService homeService;
	private final OutageService outageService;
	private final AppProperties properties;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	// ── 인스턴스 상태 ──

	/**
	 * 인스턴스의 상태 보고를 반영한다. 상태는 InstanceService.transit을 거쳐서만 바뀐다.
	 * 현재 상태와 같은 status가 다시 오면 아무것도 바꾸지 않고 200을 반환한다(PROVISIONING이면 처음 정한 배치 값을 다시 반환한다).
	 * 실행 중(RUNNING)에 새 accessInfo와 함께 다시 오면 접속 정보만 바꾼다.
	 * 허용되지 않는 전이에는 409 INVALID_TRANSITION을 반환한다.
	 */
	@Transactional
	public StatusReply reportStatus(RunnerNode runner, Long instanceId, StatusReport report) {
		requireFields(report);
		Instance instance = instanceRepository.findWithLockById(instanceId).orElseThrow(RunnerReportService::noInstance);
		if (instance.getGpu() != null && !instance.getGpu().getNode().getId().equals(runner.nodeId())) {
			// 다른 장비에 배치된 인스턴스. PROVISIONING이면 다른 카드가 먼저 선점한 것이다(backend-integration.md 2번)
			if (report.status() == InstanceStatus.PROVISIONING) {
				throw new ApiException(ErrorCode.ALREADY_PLACED);
			}
			throw noInstance();
		}
		if (report.status() == InstanceStatus.PROVISIONING) {
			return provision(runner, instance, report);
		}
		if (instance.getGpu() == null) {
			throw new ApiException(ErrorCode.INVALID_TRANSITION, "아직 배치되지 않은 인스턴스입니다. 먼저 PROVISIONING을 보고해 주세요.");
		}
		if (instance.getStatus() == report.status()) {
			if (report.status() == InstanceStatus.RUNNING) {
				String accessInfo = accessInfoJson(report.accessInfo());
				if (!Objects.equals(accessInfo, instance.getAccessInfo())) {
					instance.changeAccessInfo(accessInfo);
					log.info("인스턴스 접속 정보 변경 instanceId={} nodeId={}", instanceId, runner.nodeId());
				}
			}
			return reply(instance);
		}
		Instant at = clampOccurredAt(instance, report.occurredAt());
		String message = truncate(report.message(), MAX_MESSAGE);
		InstanceTransition transition = switch (report.status()) {
			case RUNNING -> InstanceTransition.running(accessInfoJson(report.accessInfo()), at);
			case STOPPED -> InstanceTransition.stopped(report.endReason(), message, at);
			case FAILED -> InstanceTransition.failed(report.endReason(), message, at);
			case LOST -> InstanceTransition.lost(message, at);
			case REJECTED -> InstanceTransition.rejected(message, at);
			default -> throw new IllegalStateException("requireFields가 거른 상태: " + report.status());
		};
		InstanceService.Transit result = instanceService.transit(instance.getId(), transition);
		if (!result.applied()) {
			throw invalidTransition(result.from(), report.status());
		}
		recordSystem(result.instance(), report, at);
		return reply(result.instance());
	}

	/** 시스템 변경 내용의 결과를 그 실행과 홈에 적는다. 실행 보고에는 시작할 때의 결과만, 종료 보고에는 끝날 때의 결과만 받는다 */
	private void recordSystem(Instance instance, StatusReport report, Instant at) {
		StatusReport.SystemReport system = report.system();
		if (system == null || system.outcome().atStart() != (report.status() == InstanceStatus.RUNNING)
				|| (report.status() != InstanceStatus.RUNNING && report.status() != InstanceStatus.STOPPED)) {
			return;
		}
		instance.recordSystem(system.outcome());
		homeService.recordSystem(instance.getSshUsername(), system.outcome(), instance.isSystemReset(), system.bytes(), at);
		if (system.outcome() != SystemOutcome.APPLIED && system.outcome() != SystemOutcome.NONE
				&& system.outcome() != SystemOutcome.SAVED) {
			log.info("시스템 변경 내용 결과 instanceId={} outcome={}", instance.getId(), system.outcome());
		}
	}

	/**
	 * 배치 보고(선점). 인스턴스, 장비, 카드 순서로 잠근다. 같은 인스턴스를 여러 장비의 Runner가 동시에 선점하려 해도 인스턴스 행의 잠금으로 하나씩 처리되고,
	 * 뒤에 온 쪽은 409 ALREADY_PLACED를 받는다. 받은 Runner는 컨테이너를 만들기 전이므로 그냥 손을 떼면 된다.
	 * 장비가 운영 중이 아니거나, 카드를 쓸 수 없거나, 그 카드에 인스턴스 티어의 빈 자리가 없거나, 장비의 동시 인스턴스 상한에 닿았으면 409 PLACEMENT_REFUSED다.
	 */
	private StatusReply provision(RunnerNode runner, Instance instance, StatusReport report) {
		if (report.nodeId() != null && !report.nodeId().equals(runner.nodeId())) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "nodeId는 보고하는 장비의 id여야 합니다.");
		}
		List<Integer> indexes = report.gpuIndexes() != null && !report.gpuIndexes().isEmpty() ? report.gpuIndexes()
				: List.of(report.gpuIndex());
		if (instance.getGpu() != null) {
			// 이미 이 장비에 배치되어 있다. 같은 카드면 다시 온 보고로 보고 처음 정한 값을 반환한다
			if (instance.getGpu().getDeviceIndex() != indexes.get(0)) {
				throw new ApiException(ErrorCode.ALREADY_PLACED);
			}
			return reply(instance);
		}
		if (instance.getStatus() != InstanceStatus.REQUESTED) {
			throw invalidTransition(instance.getStatus(), InstanceStatus.PROVISIONING);
		}
		Tier option = instance.getTier();
		int cardCount = option.isWhole() ? option.getCardCount() : 1;
		if (indexes.size() != cardCount || indexes.stream().distinct().count() != cardCount) {
			throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "이 인스턴스는 서로 다른 카드 %d장에 배치해야 합니다.".formatted(cardCount));
		}
		// 장비 행을 잠근다. 같은 장비의 카드에 동시에 배치되는 보고가 차례로 처리되어, 아래에서 계산한 빈 메모리가 그대로 맞는다
		Node node = nodeRepository.findWithLockById(runner.nodeId()).orElseThrow(RunnerReportService::noInstance);
		if (node.getStatus() != NodeStatus.ACTIVE) {
			throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "운영 중인 장비가 아닙니다.");
		}
		if (node.isUpdateBlocked()) {
			throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "업데이트 중인 장비입니다.");
		}
		Map<Integer, CardUse> byIndex = placementService.cards(node.getId()).stream()
				.collect(Collectors.toMap(card -> card.gpu().getDeviceIndex(), Function.identity()));
		Integer upperGib = placementService.upperBands().get(option.getId());
		List<CardUse> chosen = new ArrayList<>();
		for (int k = 0; k < indexes.size(); k++) {
			CardUse card = byIndex.get(indexes.get(k));
			if (card == null) {
				throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "보고한 번호의 그래픽카드가 이 장비에 없습니다.");
			}
			String uuid = report.gpuUuids() != null && report.gpuUuids().size() > k ? report.gpuUuids().get(k)
					: k == 0 ? report.gpuUuid() : null;
			if (uuid != null && card.gpu().getUuid() != null && !card.gpu().getUuid().equals(uuid)) {
				throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "그래픽카드의 UUID가 측정할 때와 다릅니다. 장비를 다시 측정해 주세요.");
			}
			if (!card.gpu().isAvailable()) {
				throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "지금 배치에 쓸 수 없는 그래픽카드입니다.");
			}
			if (!option.allowsGrade(card.grade()) || !card.grade().isOffered()) {
				throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "이 그래픽카드는 이 인스턴스 티어의 카드가 아닙니다.");
			}
			if (card.nodeFull()) {
				throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "장비의 동시 인스턴스 상한에 닿았습니다.");
			}
			if (card.room(option, upperGib) <= 0) {
				throw new ApiException(ErrorCode.PLACEMENT_REFUSED, option.isWhole()
						? "빈 카드가 아니거나 이 선택지의 카드 범위가 아닙니다."
						: "이 그래픽카드에 남은 메모리가 모자랍니다.");
			}
			chosen.add(card);
		}
		if (chosen.stream().map(card -> card.gpu().getModel().getId()).distinct().count() > 1) {
			throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "여러 카드는 같은 모델이어야 합니다.");
		}
		Gpu first = chosen.get(0).gpu();
		// 나눠 쓰면 가용 크기 + 손실, 통째로 쓰면 카드의 풀 전체에서 여유분을 뺀 값(카드마다 같은 모델이라 같은 값)
		int vramLimitMib = option.isWhole() ? first.getPoolMib() - first.getModel().getMarginMib()
				: instance.getUsableMib() + first.getModel().getLossMib();
		Integer computeLimitPct = PlacementService.computeLimitOf(option, first);
		int tunnelPort = tunnelPortOf(instance.getId());
		Integer notebookTunnelPort = instance.isJupyterEnabled() && properties.notebook().enabled()
				? notebookTunnelPortOf(instance.getId()) : null;
		List<Gpu> extras = chosen.stream().skip(1).map(CardUse::gpu).toList();
		InstanceService.Transit result = instanceService.transit(instance.getId(), InstanceTransition
				.provisioning(new InstanceTransition.Placement(first, vramLimitMib, computeLimitPct, tunnelPort,
						notebookTunnelPort, extras)));
		if (!result.applied()) {
			throw invalidTransition(result.from(), InstanceStatus.PROVISIONING);
		}
		log.info("인스턴스 배치 instanceId={} nodeId={} gpuIndexes={} vramLimitMib={} computeLimitPct={} tunnelPort={}",
				instance.getId(), node.getId(), indexes, vramLimitMib, computeLimitPct, tunnelPort);
		return reply(result.instance());
	}

	/**
	 * 역방향 터널 포트. 인스턴스 id로 정한다(시작 포트 + id를 범위 크기로 나눈 나머지). 저장 없이 정해지고, 장비가 몇 대든 겹치지 않는다.
	 * 범위를 한 바퀴 돌아 활성 인스턴스와 겹치면 다음 빈 포트를 찾는다(활성 인스턴스끼리의 중복은 DB의 부분 유니크 인덱스도 막는다).
	 */
	private int tunnelPortOf(Long instanceId) {
		int start = properties.runner().tunnelPortStart();
		int size = properties.runner().tunnelPortEnd() - start + 1;
		int first = (int) (instanceId % size);
		for (int i = 0; i < size; i++) {
			int port = start + (first + i) % size;
			if (!instanceRepository.existsActiveByTunnelPort(port)) {
				return port;
			}
		}
		throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "터널 포트가 모두 사용 중입니다.");
	}

	/** JupyterLab의 터널 포트. SSH 터널 포트와 같은 방식으로 노트북 포트 범위(app.notebook)에서 정한다 */
	private int notebookTunnelPortOf(Long instanceId) {
		int start = properties.notebook().tunnelPortStart();
		int size = properties.notebook().tunnelPortEnd() - start + 1;
		int first = (int) (instanceId % size);
		for (int i = 0; i < size; i++) {
			int port = start + (first + i) % size;
			if (!instanceRepository.existsActiveByNotebookTunnelPort(port)) {
				return port;
			}
		}
		throw new ApiException(ErrorCode.PLACEMENT_REFUSED, "노트북 터널 포트가 모두 사용 중입니다.");
	}

	/** 처음 보고된 카드 모델. 인스턴스 티어는 이름 규칙으로 정한다 */
	private GpuModel newModel(String name, CalibrationReport.CalibratedGpu measured) {
		GpuModel model = gpuModelRepository.save(GpuModel.of(name, measured.totalMib(), measured.lossMib(), marginOf(measured)));
		instanceTierService.applyRule(model);
		log.info("카드 모델 추가 modelId={} name={} gradeId={}", model.getId(), name,
				model.getGrade() == null ? null : model.getGrade().getId());
		return model;
	}

	private StatusReply reply(Instance instance) {
		Desired desired = desiredOf(instance.getStatus());
		if (instance.getStatus() == InstanceStatus.PROVISIONING) {
			return new StatusReply(instance.getId(), instance.getStatus(), desired, instance.getComputeLimitPct(),
					instance.getVramLimitMib(), instance.getTunnelPort(), instance.getNotebookTunnelPort());
		}
		return new StatusReply(instance.getId(), instance.getStatus(), desired);
	}

	/** 종료 중이거나 끝난 인스턴스는 STOPPED, 그 밖의 활성 인스턴스는 RUNNING */
	static Desired desiredOf(InstanceStatus status) {
		return status == InstanceStatus.STOPPING || !status.isActive() ? Desired.STOPPED : Desired.RUNNING;
	}

	/** status에 맞는 필드가 있는지. REQUESTED와 STOPPING은 백엔드가 정하는 상태라 보고할 수 없다(backend-integration.md 12번) */
	private static void requireFields(StatusReport report) {
		InstanceStatus status = report.status();
		switch (status) {
			case REQUESTED, STOPPING -> throw new ApiException(ErrorCode.VALIDATION_FAILED,
					status + "는 Runner가 보고하는 상태가 아닙니다.");
			case PROVISIONING -> {
				if (report.gpuIndex() == null && (report.gpuIndexes() == null || report.gpuIndexes().isEmpty())) {
					throw new ApiException(ErrorCode.VALIDATION_FAILED, "PROVISIONING에는 gpuIndex가 있어야 합니다.");
				}
			}
			case RUNNING -> {
				if (report.accessInfo() == null) {
					throw new ApiException(ErrorCode.VALIDATION_FAILED, "RUNNING에는 accessInfo가 있어야 합니다.");
				}
			}
			default -> {
				// 끝난 상태: 사유가 있어야 하고 그 사유로 끝나는 상태와 같아야 한다
				EndReason reason = report.endReason();
				if (reason == null) {
					throw new ApiException(ErrorCode.VALIDATION_FAILED, status + "에는 endReason이 있어야 합니다.");
				}
				if (reason.endStatus() != status) {
					throw new ApiException(ErrorCode.VALIDATION_FAILED,
							"endReason %s는 %s가 아니라 %s로 끝나는 사유입니다.".formatted(reason, status, reason.endStatus()));
				}
			}
		}
	}

	/** occurredAt이 서버 시각보다 1분 넘게 미래이면 서버 시각으로, 인스턴스 생성 시각보다 과거이면 생성 시각으로 바꾼다 */
	private Instant clampOccurredAt(Instance instance, Instant occurredAt) {
		Instant now = clock.instant();
		if (occurredAt.isAfter(now.plus(FUTURE_SLACK))) {
			log.warn("미래 시각의 상태 보고를 서버 시각으로 바꿈 instanceId={} occurredAt={} now={}", instance.getId(),
					occurredAt, now);
			return now;
		}
		if (occurredAt.isBefore(instance.getCreatedAt())) {
			log.warn("생성 전 시각의 상태 보고를 생성 시각으로 바꿈 instanceId={} occurredAt={} createdAt={}",
					instance.getId(), occurredAt, instance.getCreatedAt());
			return instance.getCreatedAt();
		}
		return occurredAt;
	}

	private String accessInfoJson(StatusReport.AccessInfo accessInfo) {
		return accessInfo == null ? null : objectMapper.writeValueAsString(accessInfo);
	}

	private static ApiException invalidTransition(InstanceStatus from, InstanceStatus to) {
		return new ApiException(ErrorCode.INVALID_TRANSITION,
				"현재 상태(%s)에서는 %s로 바꿀 수 없습니다. 동기화로 현재 상태를 다시 확인해 주세요.".formatted(from, to));
	}

	private static ApiException noInstance() {
		return new ApiException(ErrorCode.NOT_FOUND, "인스턴스를 찾을 수 없습니다.");
	}

	private static ApiException noNode() {
		return new ApiException(ErrorCode.NOT_FOUND, "장비를 찾을 수 없습니다.");
	}

	// ── 하트비트 ──

	/**
	 * 장비의 하트비트 보고를 반영한다. 자기 장비의 항목만 반영하고 나머지는 건너뛴다.
	 * reachable이 true이면 마지막 보고 시각을 UPDATE 한 번으로 갱신하고, 카드 상태와 인스턴스 사용량이 있으면 함께 기록한다.
	 * 카드 상태는 바뀐 카드만 저장한다. 사용량은 자기 장비에 배치된 활성 인스턴스의 것만 기록한다.
	 */
	@Transactional
	public void heartbeat(RunnerNode runner, HeartbeatReport report) {
		Instant now = clock.instant();
		for (HeartbeatReport.NodeBeat beat : report.nodes()) {
			if (!beat.nodeId().equals(runner.nodeId())) {
				log.debug("다른 장비의 하트비트 항목을 건너뜀 nodeId={} reporter={}", beat.nodeId(), runner.nodeId());
				continue;
			}
			if (!beat.reachable()) {
				continue;
			}
			Node node = nodeRepository.findById(runner.nodeId()).orElseThrow(RunnerReportService::noNode);
			// 끊김을 닫거나 남기는 판정은 이번 보고를 반영하기 전의 값(마지막 보고 시각, runner 시작, 부팅 시각)으로 한다
			outageService.heartbeat(node, beat.runnerStartedAt(), beat.bootedAt(), now);
			node.heartbeat(now, beat.runnerStartedAt(), beat.bootedAt());
			node.recordRunnerVersion(beat.runnerVersion());
			if (beat.cards() != null && !beat.cards().isEmpty()) {
				Map<Integer, Gpu> byIndex = gpuRepository.findAllWithNodeAndModel(runner.nodeId()).stream()
						.collect(Collectors.toMap(Gpu::getDeviceIndex, Function.identity()));
				for (HeartbeatReport.CardBeat cardBeat : beat.cards()) {
					Gpu card = byIndex.get(cardBeat.index());
					if (card == null) {
						continue;
					}
					String reason = cardBeat.available() ? null
							: Optional.ofNullable(cardBeat.reason()).filter(r -> !r.isBlank()).orElse("UNAVAILABLE");
					if (!Objects.equals(reason, card.getUnavailableReason())) {
						card.markUnavailable(reason);
						log.info("그래픽카드 상태 변경 nodeId={} gpuIndex={} unavailableReason={}", runner.nodeId(),
								card.getDeviceIndex(), reason);
					}
				}
			}
			if (beat.instances() != null && !beat.instances().isEmpty()) {
				recordUsage(runner.nodeId(), beat.instances(), now);
			}
		}
	}

	private void recordUsage(Long nodeId, Collection<HeartbeatReport.InstanceBeat> beats, Instant now) {
		Map<Long, HeartbeatReport.InstanceBeat> byId = beats.stream()
				.collect(Collectors.toMap(HeartbeatReport.InstanceBeat::instanceId, Function.identity(), (a, b) -> b));
		for (Instance instance : instanceRepository.findAllById(byId.keySet())) {
			if (instance.isActive() && instance.getGpu() != null && instance.getGpu().getNode().getId().equals(nodeId)) {
				HeartbeatReport.InstanceBeat beat = byId.get(instance.getId());
				instance.recordUsage(beat.usedMib(), beat.peakMib(), now);
				if (beat.homeUsedMib() != null) {
					homeService.recordUsage(instance.getSshUsername(), beat.homeUsedMib(), beat.homeTotalMib());
				}
			}
		}
	}

	// ── 홈 ──

	/** NAS를 붙인 Runner가 삭제 목록의 홈 이미지를 지웠다. 홈은 장비에 묶이지 않으므로 어느 장비의 Runner든 보낼 수 있다. */
	@Transactional
	public void homeDeleted(RunnerNode runner, String name) {
		log.info("홈 삭제 보고 home={} nodeId={}", name, runner.nodeId());
		homeService.markDeleted(name);
	}

	// ── 측정 ──

	/**
	 * 장비의 측정 결과를 반영한다. 자기 장비의, 측정 중(PENDING)인 장비의 보고만 받는다.
	 * 성공: 카드 모델을 찾거나 만들어 손실과 여유분을 바꾸고, 카드를 번호로 찾아 풀을 바꾸거나 만든다(지정한 자리는 그대로다).
	 * 장비는 운영 전(READY)이 되고, NODE_CALIBRATED 이벤트에 측정 원본값을 남긴다.
	 * 실패: 장비를 CALIBRATION_FAILED로 바꾸고 NODE_CALIBRATION_FAILED 이벤트에 error를 남긴다.
	 */
	@Transactional
	public NodeReply reportCalibration(RunnerNode runner, Long nodeId, CalibrationReport report) {
		if (!nodeId.equals(runner.nodeId())) {
			throw new ApiException(ErrorCode.NOT_FOUND, "장비를 찾을 수 없습니다.");
		}
		Node node = nodeRepository.findWithLockById(nodeId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "장비를 찾을 수 없습니다."));
		if (!report.success()) {
			node.calibrationFailed();
			eventService.recordNodeCalibrationFailed(node, truncate(report.error(), MAX_MESSAGE));
			log.info("장비 측정 실패 nodeId={}", nodeId);
			return new NodeReply(nodeId, node.getStatus());
		}
		if (report.gpus() == null || report.gpus().isEmpty()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "성공한 측정 보고에는 gpus가 있어야 합니다.");
		}
		Map<Integer, Gpu> existing = gpuRepository.findAllWithNodeAndModel(nodeId).stream()
				.collect(Collectors.toMap(Gpu::getDeviceIndex, Function.identity()));
		Map<String, GpuModel> models = new LinkedHashMap<>();
		for (CalibrationReport.CalibratedGpu measured : report.gpus()) {
			String modelName = truncate(measured.model().strip(), MAX_NAME);
			GpuModel model = models.computeIfAbsent(modelName, name -> gpuModelRepository.findByName(name)
					.orElseGet(() -> newModel(name, measured)));
			model.recalibrate(measured.totalMib(), measured.lossMib(), marginOf(measured));
			Gpu card = existing.get(measured.index());
			if (card == null) {
				gpuRepository.save(Gpu.of(node, model, measured.index(), measured.uuid(), measured.poolMib()));
			} else {
				card.recalibrate(model, measured.uuid(), measured.poolMib());
			}
		}
		node.calibrated(report.driverVersion(), report.cpuCores(), report.ramMib(), report.diskGb(),
				report.recommendedMaxInstances(), clock.instant());
		eventService.recordNodeCalibrated(node, report);
		log.info("장비 측정 반영 nodeId={} gpus={} maxInstances={}", nodeId, report.gpus().size(), node.getMaxInstances());
		return new NodeReply(nodeId, node.getStatus());
	}

	/** 여유분. Runner가 보낸 값이 있으면 그 값(최소 64), 없으면 Runner와 같은 식 max(64, 32단위로 올린 (초과분 + 32))로 구한다 */
	static int marginOf(CalibrationReport.CalibratedGpu measured) {
		if (measured.marginMib() != null) {
			return Math.max(measured.marginMib(), MIN_MARGIN_MIB);
		}
		int value = measured.overshootMib() + 32;
		int ceil32 = value <= 0 ? 0 : (value + 31) / 32 * 32;
		return Math.max(ceil32, MIN_MARGIN_MIB);
	}

	// ── 연결 ──

	/**
	 * 서버의 연결 보고를 반영한다. 같은 보고가 다시 와도 같은 장비로 이어진다.
	 * machineId로 장비를 찾고, 없으면 등록 대기(DISCOVERED) 장비를 만들고 NODE_CONNECTED 이벤트를 남긴다.
	 * 이름은 hostname이고 같은 이름의 장비가 있으면 뒤에 -2, -3을 붙인다. 있으면 주소, 드라이버, CPU, RAM, 디스크, 카드 요약을 새 값으로 바꾼다.
	 * 장비에 토큰이 없으면(처음 연결했거나 관리자가 초기화했으면) 장비별 토큰을 새로 발급해 응답에 한 번만 담는다.
	 */
	@Transactional
	public ConnectReply connect(ConnectReport report) {
		Instant now = clock.instant();
		String machineId = report.machineId().strip();
		String host = truncate(report.address().strip(), 100);
		Node node = nodeRepository.findWithLockByMachineId(machineId).orElse(null);
		boolean created = node == null;
		if (created) {
			node = nodeRepository.saveAndFlush(Node.discovered(machineId, uniqueName(report.hostname()), host, now));
		}
		node.recordConnect(host, truncate(report.driverVersion(), 30), report.cpuCores(), report.ramMib(),
				report.diskGb(), reportedGpus(report.gpus()), now);
		String token = null;
		if (!node.hasToken()) {
			token = NodeTokens.generate();
			node.issueToken(NodeTokens.hash(token), now);
		}
		if (created) {
			eventService.recordNodeConnected(node);
		}
		log.info("서버 연결 보고 nodeId={} created={} tokenIssued={}", node.getId(), created, token != null);
		return new ConnectReply(node.getId(), node.getStatus(), token);
	}

	/** 호스트 이름을 장비 이름으로 쓴다. 같은 이름이 있으면 -2, -3을 붙인다 */
	private String uniqueName(String hostname) {
		String base = truncate(hostname.strip(), MAX_NAME - 4);
		if (!nodeRepository.existsByName(base)) {
			return base;
		}
		for (int i = 2;; i++) {
			String name = base + "-" + i;
			if (!nodeRepository.existsByName(name)) {
				return name;
			}
		}
	}

	/** 카드 요약. 예: NVIDIA RTX A6000 × 2 */
	private static String reportedGpus(List<ConnectReport.ConnectedGpu> gpus) {
		if (gpus.isEmpty()) {
			return null;
		}
		Map<String, Long> counts = gpus.stream()
				.collect(Collectors.groupingBy(gpu -> gpu.model().strip(), LinkedHashMap::new, Collectors.counting()));
		String summary = counts.entrySet().stream()
				.map(entry -> entry.getKey() + " × " + entry.getValue())
				.collect(Collectors.joining(", "));
		return truncate(summary, MAX_REPORTED_GPUS);
	}

	private static String truncate(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}
}
