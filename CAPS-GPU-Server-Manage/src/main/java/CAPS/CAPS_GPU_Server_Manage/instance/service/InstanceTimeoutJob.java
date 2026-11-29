package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 요청 무응답 처리. Runner가 제한 시간(app.runner.request-timeout-seconds) 안에 가져가지 않은 인스턴스 요청을 끝낸다.
 * 한 건씩 행을 잠그고 상태 전이를 한 곳(InstanceService)에서 처리하므로, 그사이 Runner의 보고가 먼저 온 인스턴스는 건드리지 않는다.
 * 백엔드는 한 대만 실행되므로 중복 실행을 방지하는 장치는 두지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InstanceTimeoutJob {

	private final InstanceRepository instanceRepository;
	private final InstanceService instanceService;
	private final AppProperties properties;
	private final Clock clock;

	/** 30초마다 */
	@Scheduled(fixedDelay = 30 * 1000)
	public void run() {
		Instant createdBefore = clock.instant().minusSeconds(properties.runner().requestTimeoutSeconds());
		for (Long instanceId : instanceRepository.findUnansweredIds(createdBefore)) {
			try {
				instanceService.expireUnanswered(instanceId, createdBefore);
			} catch (RuntimeException e) {
				// 한 건이 실패해도 나머지는 처리한다. 실패한 것은 다음 차례에 다시 확인한다
				log.error("요청 무응답 처리 실패 instanceId={}", instanceId, e);
			}
		}
	}
}
