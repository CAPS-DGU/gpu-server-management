package CAPS.CAPS_GPU_Server_Manage.event.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.repository.EventRepository;
import CAPS.CAPS_GPU_Server_Manage.event.repository.EventRepositoryCustom.ChargingUser;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 크레딧 점검. 감소 속도가 0보다 크고 남은 시간이 1시간 미만인 사용자에게 CREDIT_LOW를 남긴다.
 * 추정 잔액, 감소 속도, 남은 시간은 내 크레딧(GET /users/me/credits)과 같은 식(CreditMath)으로 구한다.
 * 같은 사용자에게는 24시간에 한 번만 남긴다. 마지막 CREDIT_LOW를 남긴 지 24시간이 지나지 않았으면 건너뛴다.
 * 크레딧 강제가 꺼져 있어도 알린다. 켜져 있으면 다 쓸 때 인스턴스가 중지된다는 것도 함께 알린다(중지는 instance 도메인의 CreditStopJob이 한다).
 * 백엔드는 한 대만 실행되므로 중복 실행을 방지하는 장치는 두지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CreditLowJob {

	/** 남은 시간이 이 값보다 적으면 알린다 */
	private static final BigDecimal LOW_HOURS = BigDecimal.ONE;

	/** 같은 사용자에게 다시 알리기까지 두는 간격 */
	private static final Duration QUIET = Duration.ofHours(24);

	private final EventRepository eventRepository;
	private final EventService eventService;
	private final Clock clock;
	private final OutageService outageService;
	private final CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService creditService;
	private final CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties properties;

	/** 크레딧이 곧 소진되는 사용자 한 명과 판정에 사용한 값 */
	private record Low(User user, BigDecimal balance, BigDecimal burnRate, BigDecimal hoursLeft) {
	}

	/** 5분마다 */
	@Scheduled(fixedDelay = 5 * 60 * 1000)
	public void run() {
		Instant now = clock.instant();
		Map<Long, Low> low = findLow(now);
		if (low.isEmpty()) {
			return;
		}
		Set<Long> notified = eventRepository.findUserIdsNotifiedAfter(EventType.CREDIT_LOW, now.minus(QUIET),
				low.keySet());
		for (Low one : low.values()) {
			Long userId = one.user().getId();
			if (notified.contains(userId)) {
				continue;
			}
			try {
				eventService.recordCreditLow(one.user(), one.balance(), one.burnRate(), one.hoursLeft(),
						properties.credit().enforce());
			} catch (RuntimeException e) {
				// 한 명이 실패해도 나머지는 처리한다. 실패한 것은 다음 차례에 다시 확인한다
				log.error("크레딧 점검 실패 userId={}", userId, e);
			}
		}
	}

	/** 과금 중인 인스턴스가 있는 사용자 중 남은 시간이 1시간 미만인 사용자. 결과 맵의 키는 사용자 id다. */
	private Map<Long, Low> findLow(Instant now) {
		Map<Long, User> users = new LinkedHashMap<>();
		Map<Long, List<Charging>> charging = new LinkedHashMap<>();
		for (ChargingUser one : eventRepository.findCharging()) {
			Long userId = one.user().getId();
			users.putIfAbsent(userId, one.user());
			charging.computeIfAbsent(userId, id -> new ArrayList<>()).add(one.charging());
		}
		Map<Long, Low> low = new LinkedHashMap<>();
		charging.forEach((userId, mine) -> {
			User user = users.get(userId);
			// 남은 혜택과 잔액을 합해 더 쓸 수 있는 양
			BigDecimal balance = creditService.estimate(userId, user.getCreditBalance(), now).available();
			BigDecimal burnRate = CreditMath.burnRate(mine, now, outageService::unbilledSeconds);
			// 감소 속도가 0이면(요율이 0인 티어뿐이면) 남은 시간이 없다(null). 줄어들지 않으므로 알리지 않는다
			BigDecimal hoursLeft = CreditMath.hoursLeft(balance, burnRate);
			if (hoursLeft != null && hoursLeft.compareTo(LOW_HOURS) < 0) {
				low.put(userId, new Low(user, balance, burnRate, hoursLeft));
			}
		});
		return low;
	}
}
