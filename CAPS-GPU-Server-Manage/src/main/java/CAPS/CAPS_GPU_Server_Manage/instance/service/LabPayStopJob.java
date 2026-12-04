package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import CAPS.CAPS_GPU_Server_Manage.credit.service.LabCreditService;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventMessages;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.repository.LabRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 1분마다 연구실이 더 낼 수 없는 인스턴스를 중지한다(TF장 정상원, 2026-12-03 K). 세 가지 경우다.
 * 구성원에서 빠진 지 1시간이 지난 것(instance.pay_ends_at, LAB_REMOVED): 크레딧 강제와 관계없이 중지한다.
 * 연구실의 이번 주 크레딧을 다 쓴 것(LAB_CREDIT_EXHAUSTED), 구성원이 주간 한도를 다 쓴 것(LAB_LIMIT_REACHED): 크레딧 강제가 켜져 있을 때만 중지한다.
 * 중지는 보통의 종료와 같아서 홈은 그대로이고, 사용자는 자신의 크레딧으로 같은 이름의 인스턴스를 다시 시작할 수 있다.
 * 사용자의 잔액으로 넘겨서 계속 실행하지는 않는다: 누가 낼지는 만들 때 사용자가 정한 것이고, 모르는 사이에 잔액이 줄면 안 된다.
 * 1시간 전의 예고는 event 도메인의 LabCreditLowJob이 남긴다. 한 건이 실패해도 나머지는 처리하고, 실패한 건은 다음 차례에 다시 확인한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LabPayStopJob {

	private final InstanceRepository instanceRepository;
	private final InstanceService instanceService;
	private final LabCreditService labCreditService;
	private final LabRepository labRepository;
	private final EventService eventService;
	private final AppProperties properties;
	private final TransactionTemplate transaction;
	private final Clock clock;

	@Scheduled(fixedDelay = 60 * 1000, initialDelay = 75 * 1000)
	public void run() {
		Instant now = clock.instant();
		List<Long> ended = transaction.execute(status -> instanceRepository.findIdsPayEnded(now, InstanceStatus.ACTIVE));
		for (Long instanceId : ended) {
			try {
				transaction.executeWithoutResult(status -> stop(instanceRepository.findById(instanceId).orElseThrow(),
						EndReason.LAB_REMOVED));
			} catch (RuntimeException e) {
				log.warn("연구실 지원 종료에 따른 중지 실패 instanceId={}", instanceId, e);
			}
		}
		if (!properties.credit().enforce()) {
			return;
		}
		List<Long> labIds = transaction.execute(status -> instanceRepository.findLabIdsCharging());
		for (Long labId : labIds) {
			try {
				transaction.executeWithoutResult(status -> check(labId, now));
			} catch (RuntimeException e) {
				log.warn("연구실 크레딧 소진 확인 실패 labId={}", labId, e);
			}
		}
	}

	/** 한 연구실을 확인한다. 연구실의 크레딧이나 구성원의 주간 한도를 다 쓴 인스턴스를 중지하고, 중지한 수를 반환한다 */
	int check(Long labId, Instant now) {
		Lab lab = labRepository.findById(labId).orElseThrow();
		LabCreditService.Budget budget = labCreditService.budget(lab, now);
		boolean labEmpty = budget.remaining().signum() <= 0;
		int stopped = 0;
		for (Instance instance : instanceRepository.findPaidByLab(labId, InstanceStatus.ACTIVE)) {
			if (instance.getCreditPerHour().signum() == 0) {
				continue;
			}
			User owner = instance.getUser();
			BigDecimal limit = owner.getLabWeeklyLimit();
			boolean limitReached = limit != null && budget.usedBy(owner.getId()).compareTo(limit) >= 0;
			if (!labEmpty && !limitReached) {
				continue;
			}
			if (stop(instance, labEmpty ? EndReason.LAB_CREDIT_EXHAUSTED : EndReason.LAB_LIMIT_REACHED)) {
				stopped++;
			}
		}
		return stopped;
	}

	/** 이미 종료 중이거나 끝난 인스턴스에는 적용되지 않는다(false를 반환한다) */
	private boolean stop(Instance instance, EndReason reason) {
		InstanceService.Transit result = instanceService.transit(instance.getId(),
				InstanceTransition.stopping(reason, EventMessages.labStopped(reason)));
		if (result.applied()) {
			eventService.recordLabCreditStopped(instance, reason);
			log.info("연구실 크레딧으로 낼 수 없어 중지 instanceId={} userId={} reason={}", instance.getId(),
					instance.getUser().getId(), reason);
		}
		return result.applied();
	}
}
