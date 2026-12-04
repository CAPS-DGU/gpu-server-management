package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Clock;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventMessages;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 1분마다 크레딧을 다 쓴 사용자의 인스턴스를 중지한다. 크레딧 강제가 켜져 있을 때만 한다(app.credit.enforce).
 * 잔액은 0 아래로 내려가지 않으므로(정상원 결정, 2026-12-03), 다 쓴 뒤에도 실행하게 두면 그때부터는 차감 없이 쓰게 된다.
 * 다 썼는지는 생성 확인과 같은 값으로 판정한다: 남은 혜택과 추정 잔액의 합(CreditService.estimate의 available)이 0이면 다 쓴 것이다.
 * 중지는 보통의 종료와 같아서 홈은 그대로이고, 크레딧을 받으면 같은 이름으로 다시 시작할 수 있다. 요율이 0인 인스턴스는 그대로 둔다.
 * 1시간 전의 예고는 크레딧 점검(event 도메인의 CreditLowJob)이 남긴다.
 * 한 명이 실패해도 나머지는 처리하고, 실패한 건은 다음 차례에 다시 확인한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CreditStopJob {

	private final InstanceRepository instanceRepository;
	private final InstanceService instanceService;
	private final CreditService creditService;
	private final UserService userService;
	private final EventService eventService;
	private final AppProperties properties;
	private final TransactionTemplate transaction;
	private final Clock clock;

	@Scheduled(fixedDelay = 60 * 1000, initialDelay = 60 * 1000)
	public void run() {
		if (!properties.credit().enforce()) {
			return;
		}
		List<Long> userIds = transaction.execute(status -> instanceRepository.findUserIdsCharging());
		for (Long userId : userIds) {
			try {
				transaction.executeWithoutResult(status -> check(userId));
			} catch (RuntimeException e) {
				log.warn("크레딧 소진 확인 실패 userId={}", userId, e);
			}
		}
	}

	/** 한 사용자를 확인한다. 다 썼으면 요율이 0보다 큰 활성 인스턴스를 모두 중지하고, 중지한 수를 반환한다 */
	int check(Long userId) {
		if (creditService.estimate(userId, userService.creditBalance(userId), clock.instant()).available().signum() > 0) {
			return 0;
		}
		int stopped = 0;
		for (Instance instance : instanceRepository.findByUserIdAndStatusIn(userId, InstanceStatus.ACTIVE)) {
			// 요율이 0인 것과 연구실이 내는 것은 사용자의 크레딧과 관계가 없다(연구실이 내는 것은 LabPayStopJob이 확인한다)
			if (instance.getCreditPerHour().signum() == 0 || instance.getPaidLab() != null) {
				continue;
			}
			// 이미 종료 중인 인스턴스에는 적용되지 않는다(applied가 false다)
			InstanceService.Transit result = instanceService.transit(instance.getId(),
					InstanceTransition.stopping(EndReason.CREDIT_EXHAUSTED, EventMessages.creditStopped()));
			if (result.applied()) {
				eventService.recordCreditStopped(instance);
				stopped++;
				log.info("크레딧 소진으로 중지 instanceId={} userId={}", instance.getId(), userId);
			}
		}
		return stopped;
	}
}
