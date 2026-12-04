package CAPS.CAPS_GPU_Server_Manage.outage.service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.NodeOutage;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.OutageCause;
import CAPS.CAPS_GPU_Server_Manage.outage.repository.NodeOutageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 장비의 보고 끊김 기록. 감시 작업(NodeMonitorJob)이 끊긴 장비를 찾으면 진행 중인 끊김을 열고, 하트비트가 다시 오면 닫으며 원인을 정한다.
 * 감시가 알아채기 전에 다시 온 짧은 끊김도 하트비트가 닫힌 끊김으로 남긴다. 사용자에게는 모두 "되던 인스턴스가 안 되던" 시간이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutageService {

	/** 부팅 시각은 커널이 초 단위로 알려 주고 시계 보정으로 조금 움직일 수 있다. 이보다 크게 바뀌어야 재시작으로 본다 */
	private static final Duration BOOT_JITTER = Duration.ofSeconds(60);
	/** runner 시작 시각의 허용 오차 */
	private static final Duration RUNNER_JITTER = Duration.ofSeconds(2);
	/** 백엔드가 멈춘 때와 보고가 끊긴 때가 이만큼 안이면 같은 때로 본다 */
	private static final Duration SAME_MOMENT = Duration.ofMinutes(1);

	private final NodeOutageRepository outageRepository;
	private final InstanceRepository instanceRepository;
	private final ServiceRunTracker serviceRun;
	private final AppProperties properties;

	/** 보고가 끊긴 장비. 진행 중인 끊김이 없으면 연다(시작은 마지막 보고 시각). 마지막 보고가 없던 장비는 남기지 않는다 */
	@Transactional
	public void silent(Node node, Instant now) {
		if (node.getLastHeartbeatAt() == null || outageRepository.findOpen(node.getId()).isPresent()) {
			return;
		}
		NodeOutage outage = outageRepository.save(NodeOutage.open(node, node.getLastHeartbeatAt(), now, activeInstanceIds(node)));
		log.warn("장비 보고 끊김 기록 nodeId={} outageId={} since={} instances={}", node.getId(), outage.getId(),
				outage.getStartedAt(), outage.getInstanceIds().size());
	}

	/**
	 * 하트비트가 왔다. node는 아직 이번 보고를 반영하기 전이다(마지막 보고 시각, runner 시작 시각, 부팅 시각이 이전 값).
	 * 진행 중인 끊김이 있으면 닫고, 없어도 이전 보고와의 간격이 끊김 기준보다 길면 닫힌 끊김을 남긴다.
	 */
	@Transactional
	public Optional<NodeOutage> heartbeat(Node node, Instant runnerStartedAt, Instant bootedAt, Instant now) {
		Optional<NodeOutage> open = outageRepository.findOpen(node.getId());
		NodeOutage outage;
		if (open.isPresent()) {
			outage = open.get();
		} else {
			Instant previous = node.getLastHeartbeatAt();
			if (previous == null || !previous.isBefore(now.minusSeconds(properties.node().offlineSeconds()))) {
				return Optional.empty();
			}
			outage = outageRepository.save(NodeOutage.open(node, previous, now, activeInstanceIds(node)));
		}
		// 자동 업데이트를 허락받은 장비가 끊겼다 돌아온 것은 예정된 재시작이다
		OutageCause cause = node.isUpdating() ? OutageCause.UPDATE : cause(outage, runnerStartedAt, bootedAt, now);
		outage.close(now, cause);
		log.info("장비 보고 재개 nodeId={} outageId={} seconds={} cause={}", node.getId(), outage.getId(),
				outage.duration(now).getSeconds(), cause);
		return Optional.of(outage);
	}

	/** 장비의 끊김 중 과금을 멈추는 것이 [from, to)와 겹치는 초. 정산과 추정 잔액이 사용한다 */
	@Transactional(readOnly = true)
	public long unbilledSeconds(Long nodeId, Instant from, Instant to) {
		if (nodeId == null || from == null || to == null || !from.isBefore(to)) {
			return 0;
		}
		return outageRepository.findOverlapping(nodeId, from, to).stream()
				.filter(NodeOutage::pausesCharging)
				.mapToLong(outage -> outage.overlapSeconds(from, to))
				.sum();
	}

	/**
	 * 원인 판정. 부팅 시각이 바뀌었으면 서버 재시작, runner 시작 시각이 바뀌었으면 runner 재시작,
	 * 둘 다 그대로이고 백엔드 탓이면 백엔드 재시작, 그 밖에는 연결 끊김이다. 비교할 값이 없으면 UNKNOWN이다.
	 * 백엔드 탓은 보고가 이전 백엔드가 멈출 무렵에 끊겼고(앞뒤 1분) 이번 백엔드가 시작한 뒤 곧(시작 유예 + 1분 안) 다시 온 경우뿐이다.
	 * 배포하는 동안 실제로 연결이 끊긴 장비를 백엔드 탓으로 돌려 과금하지 않도록 좁게 본다.
	 */
	OutageCause cause(NodeOutage outage, Instant runnerStartedAt, Instant bootedAt, Instant now) {
		if (changed(outage.getBootedBefore(), bootedAt, BOOT_JITTER)) {
			return OutageCause.REBOOT;
		}
		if (changed(outage.getRunnerStartedBefore(), runnerStartedAt, RUNNER_JITTER)) {
			return OutageCause.RUNNER_RESTART;
		}
		if (backendCaused(outage, now)) {
			return OutageCause.BACKEND_RESTART;
		}
		if (outage.getRunnerStartedBefore() == null || runnerStartedAt == null) {
			return OutageCause.UNKNOWN;
		}
		return OutageCause.NETWORK;
	}

	private boolean backendCaused(NodeOutage outage, Instant now) {
		Instant previousEnd = serviceRun.previousEnd();
		Instant started = serviceRun.startedAt();
		if (previousEnd == null) {
			return false;
		}
		boolean stoppedWithBackend = !outage.getStartedAt().isBefore(previousEnd.minus(SAME_MOMENT))
				&& !outage.getStartedAt().isAfter(started);
		boolean backSoonAfterStart = !now.isAfter(started.plus(properties.node().startupGrace()).plus(SAME_MOMENT));
		return stoppedWithBackend && backSoonAfterStart;
	}

	private static boolean changed(Instant before, Instant after, Duration jitter) {
		return before != null && after != null && Duration.between(before, after).abs().compareTo(jitter) > 0;
	}

	private Set<Long> activeInstanceIds(Node node) {
		Set<Long> ids = new LinkedHashSet<>();
		for (Instance instance : instanceRepository.findActiveOnNode(node.getId())) {
			ids.add(instance.getId());
		}
		return ids;
	}

	@Transactional(readOnly = true)
	public List<NodeOutage> overlapping(Instant from, Instant to) {
		return outageRepository.findAllOverlapping(from, to);
	}
}
