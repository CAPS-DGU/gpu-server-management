package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.setting.service.SettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 1분마다 실행 중인 인스턴스의 실행 시간 상한을 확인한다. 상한의 알림 시간(기본 30분) 전에 한 번 알리고, 상한에 닿으면 보통의 종료처럼 중지한다.
 * 홈은 그대로라 사용자는 다시 시작할 수 있다. 한 건이 실패해도 나머지는 처리하고, 실패한 건은 다음 차례에 다시 확인한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RunTimeLimitJob {

	private final InstanceRepository instanceRepository;
	private final InstanceService instanceService;
	private final RunTimeLimitService limitService;
	private final SettingService settingService;
	private final EventService eventService;
	private final TransactionTemplate transaction;
	private final Clock clock;

	@Scheduled(fixedDelay = 60 * 1000, initialDelay = 60 * 1000)
	public void run() {
		if (settingService.runTimeLimit() == null) {
			return;
		}
		List<Long> ids = transaction.execute(status -> instanceRepository.findAllByStatus(InstanceStatus.RUNNING).stream()
				.map(Instance::getId).toList());
		for (Long id : ids) {
			try {
				transaction.executeWithoutResult(status -> check(id));
			} catch (RuntimeException e) {
				log.warn("실행 시간 상한 확인 실패 instanceId={}", id, e);
			}
		}
	}

	void check(Long instanceId) {
		Instance instance = instanceRepository.findById(instanceId).orElse(null);
		Instant now = clock.instant();
		Instant stopsAt = instance == null ? null : limitService.stopsAt(instance, now);
		if (stopsAt == null) {
			return;
		}
		long hours = settingService.runTimeLimit().toHours();
		if (!now.isBefore(stopsAt)) {
			InstanceService.Transit result = instanceService.transit(instanceId,
					InstanceTransition.stopping(EndReason.TIME_LIMIT, CAPS.CAPS_GPU_Server_Manage.event.domain.EventMessages.runTimeStopped(hours)));
			if (result.applied()) {
				eventService.recordRunTimeStopped(instance, hours);
				log.info("실행 시간 상한으로 중지 instanceId={} hours={}", instanceId, hours);
			}
			return;
		}
		Duration warning = settingService.runTimeWarning();
		if (instance.getRunLimitWarnedAt() == null && !warning.isZero() && !now.isBefore(stopsAt.minus(warning))) {
			instance.markRunLimitWarned(now);
			eventService.recordRunTimeWarning(instance, Math.max(1, Duration.between(now, stopsAt).toMinutes()), hours);
			log.info("실행 시간 상한 예고 instanceId={} stopsAt={}", instanceId, stopsAt);
		}
	}
}
