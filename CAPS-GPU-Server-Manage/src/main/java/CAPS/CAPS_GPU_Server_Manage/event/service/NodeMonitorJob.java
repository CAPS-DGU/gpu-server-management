package CAPS.CAPS_GPU_Server_Manage.event.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.repository.EventRepository;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import CAPS.CAPS_GPU_Server_Manage.outage.service.ServiceRunTracker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 장비 보고 끊김 감시. 운영 전, 정상, 비우는 중인 장비의 보고가 끊기면 NODE_OFFLINE을, 재개되면 NODE_ONLINE을 한 번씩 남긴다.
 * 끊겼는지는 장비 화면의 online과 같은 기준으로 판정한다(마지막 보고가 app.node.offline-seconds보다 오래됐는가).
 * 이미 남겼는지는 따로 표시해 두지 않고 장비마다 마지막으로 남긴 끊김 또는 재개 이벤트로 판별한다. 그래서 보고가 계속 없는 장비에도 한 번만 남는다.
 * 실행 중인 인스턴스는 건드리지 않는다. 백엔드는 한 대만 실행되므로 중복 실행을 방지하는 장치는 두지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NodeMonitorJob {

	private final EventRepository eventRepository;
	private final EventService eventService;
	private final AppProperties properties;
	private final Clock clock;
	private final OutageService outageService;
	private final ServiceRunTracker serviceRun;

	/** 10초마다 */
	@Scheduled(fixedDelay = 10 * 1000)
	public void run() {
		Instant now = clock.instant();
		int offlineSeconds = properties.node().offlineSeconds();
		// 백엔드가 막 시작했으면 runner들이 다시 연결할 때까지 판정하지 않는다. 멈춰 있던 시간은 다시 온 보고가 끊김으로 남긴다
		if (now.isBefore(serviceRun.startedAt().plus(properties.node().startupGrace()))) {
			return;
		}
		Map<Long, EventType> latest = eventRepository.findLatestHeartbeatEventTypes();
		for (Node node : eventRepository.findWatchedNodes()) {
			boolean online = node.isOnline(now, offlineSeconds);
			if (!online) {
				// 진행 중인 끊김이 없으면 연다(이미 있으면 아무것도 하지 않는다)
				try {
					outageService.silent(node, now);
				} catch (RuntimeException e) {
					log.error("장비 보고 끊김 기록 실패 nodeId={}", node.getId(), e);
				}
			}
			boolean knownOffline = latest.get(node.getId()) == EventType.NODE_OFFLINE;
			if (online != knownOffline) {
				// 지금 상태가 마지막으로 남긴 이벤트와 같으면 건너뛴다(보고가 오고 있는데 마지막 이벤트가 끊김이 아니거나, 끊겼는데 이미 끊김을 남겼다)
				continue;
			}
			try {
				if (online) {
					eventService.recordNodeOnline(node);
				} else {
					eventService.recordNodeOffline(node, offlineSeconds);
				}
			} catch (RuntimeException e) {
				// 한 대가 실패해도 나머지는 처리한다. 실패한 것은 다음 차례에 다시 확인한다
				log.error("장비 보고 끊김 감시 실패 nodeId={}", node.getId(), e);
			}
		}
	}
}
