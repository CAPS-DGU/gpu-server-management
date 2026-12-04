package CAPS.CAPS_GPU_Server_Manage.event.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import CAPS.CAPS_GPU_Server_Manage.credit.service.LabCreditService;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.repository.EventRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.repository.LabRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 5분마다 연구실 크레딧을 점검한다(TF장 정상원, 2026-12-03 K). 연구실이 내는 과금 중인 인스턴스가 있는 연구실만 본다.
 * 연구실의 이번 주 크레딧이 1시간 안에 소진되면, 연구실 크레딧으로 실행 중인 구성원과 책임자에게 LAB_CREDIT_LOW를 남긴다.
 * 구성원이 자신의 주간 한도에 1시간 안에 닿으면 그 구성원에게 LAB_LIMIT_LOW를 남긴다.
 * 같은 사람에게 같은 종류는 24시간에 한 번만 알린다. 개인 크레딧의 점검(CreditLowJob)과 같은 식(CreditMath)과 같은 기준(1시간)이다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LabCreditLowJob {

	private static final BigDecimal LOW_HOURS = BigDecimal.ONE;
	private static final Duration QUIET = Duration.ofHours(24);

	private final InstanceRepository instanceRepository;
	private final LabRepository labRepository;
	private final UserRepository userRepository;
	private final LabCreditService labCreditService;
	private final EventRepository eventRepository;
	private final EventService eventService;
	private final TransactionTemplate transaction;
	private final Clock clock;

	@Scheduled(fixedDelay = 5 * 60 * 1000, initialDelay = 90 * 1000)
	public void run() {
		Instant now = clock.instant();
		for (Long labId : transaction.execute(status -> instanceRepository.findLabIdsCharging())) {
			try {
				transaction.executeWithoutResult(status -> check(labId, now));
			} catch (RuntimeException e) {
				// 한 연구실이 실패해도 나머지는 처리한다. 실패한 것은 다음 차례에 다시 확인한다
				log.error("연구실 크레딧 점검 실패 labId={}", labId, e);
			}
		}
	}

	/** 한 연구실을 점검하고, 남긴 알림의 수를 반환한다 */
	int check(Long labId, Instant now) {
		Lab lab = labRepository.findById(labId).orElseThrow();
		LabCreditService.Budget budget = labCreditService.budget(lab, now);
		// 연구실 크레딧으로 실행 중인 구성원
		Map<Long, User> running = new LinkedHashMap<>();
		userRepository.findAllById(budget.burnByUser().keySet()).forEach(user -> running.put(user.getId(), user));
		int recorded = 0;

		boolean labLow = budget.hoursLeft() != null && budget.hoursLeft().compareTo(LOW_HOURS) < 0;
		if (labLow) {
			Map<Long, User> recipients = new LinkedHashMap<>(running);
			userRepository.findByLabIdAndLabHeadTrueOrderByNameAscIdAsc(labId)
					.forEach(head -> recipients.putIfAbsent(head.getId(), head));
			Set<Long> notified = eventRepository.findUserIdsNotifiedAfter(EventType.LAB_CREDIT_LOW, now.minus(QUIET),
					recipients.keySet());
			for (User user : recipients.values()) {
				if (!notified.contains(user.getId())) {
					eventService.recordLabCreditLow(user, lab, budget.remaining(), budget.burnRatePerHour(), budget.hoursLeft());
					recorded++;
				}
			}
		}

		Set<Long> limitNotified = eventRepository.findUserIdsNotifiedAfter(EventType.LAB_LIMIT_LOW, now.minus(QUIET),
				running.keySet());
		for (User user : running.values()) {
			BigDecimal toLimit = budget.hoursToLimit(user.getId(), user.getLabWeeklyLimit());
			if (toLimit == null || toLimit.compareTo(LOW_HOURS) >= 0 || limitNotified.contains(user.getId())) {
				continue;
			}
			// 연구실의 크레딧이 한도보다 먼저 소진되면 위의 알림으로 충분하다
			if (labLow && budget.hoursLeft().compareTo(toLimit) <= 0) {
				continue;
			}
			eventService.recordLabLimitLow(user, lab, user.getLabWeeklyLimit(), budget.usedBy(user.getId()), toLimit);
			recorded++;
		}
		return recorded;
	}
}
