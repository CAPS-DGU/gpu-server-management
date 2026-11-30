package CAPS.CAPS_GPU_Server_Manage.access;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.auth.service.LoginSessionService;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 계정의 이용 기간(users.access_until). 한 시간마다
 * <ul>
 * <li>끝나기 14일 전과 3일 전에 계정 주인에게 알린다(같은 끝나는 날과 단계에는 한 번)</li>
 * <li>끝난 계정의 실행 중인 인스턴스를 멈추고 로그인 세션을 지운다. 로그인과 API 호출은 인증 단계에서 이미 거절된다</li>
 * </ul>
 * 홈은 지우지 않는다(쓰지 않은 홈은 기존 규칙대로 90일 뒤에 지워진다). 관리자가 기간을 늘리면 바로 다시 쓸 수 있다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AccessPeriodJob {

	static final List<Long> NOTICE_DAYS = List.of(14L, 3L);
	static final String ENDED_MESSAGE = "계정의 이용 기간이 끝나 중지했습니다. 관리자에게 연장을 요청할 수 있습니다.";

	private final JPAQueryFactory queryFactory;
	private final InstanceService instanceService;
	private final EventService eventService;
	private final LoginSessionService loginSessionService;
	private final StringRedisTemplate redis;
	private final Clock clock;

	/** 끝나는 날 다음 날 0시 1분(서울)에 바로 멈춘다. 그 밖에는 한 시간마다 */
	@Scheduled(cron = "0 1 0 * * *", zone = "Asia/Seoul")
	public void atMidnight() {
		run();
	}

	@Scheduled(fixedDelay = 60 * 60 * 1000, initialDelay = 2 * 60 * 1000)
	public void run() {
		LocalDate today = LocalDate.now(clock.withZone(UserService.SEOUL));
		notifyEnding(today);
		stopEnded(today);
	}

	void notifyEnding(LocalDate today) {
		List<User> soon = queryFactory.selectFrom(user)
				.where(user.status.eq(UserStatus.ACTIVE), user.accessUntil.goe(today),
						user.accessUntil.loe(today.plusDays(NOTICE_DAYS.get(0))))
				.fetch();
		for (User u : soon) {
			long daysLeft = ChronoUnit.DAYS.between(today, u.getAccessUntil());
			// 14일 단계: 4~14일 남았을 때, 3일 단계: 0~3일 남았을 때. 같은 끝나는 날과 단계에는 한 번만
			Long stage = daysLeft <= NOTICE_DAYS.get(1) ? NOTICE_DAYS.get(1) : NOTICE_DAYS.get(0);
			String key = "access-ending:%d:%s:%d".formatted(u.getId(), u.getAccessUntil(), stage);
			try {
				if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, "1", Duration.ofDays(30)))) {
					eventService.recordAccessEnding(u, u.getAccessUntil(), daysLeft);
					log.info("이용 기간 종료 예고 userId={} accessUntil={} daysLeft={}", u.getId(), u.getAccessUntil(), daysLeft);
				}
			} catch (RuntimeException e) {
				log.warn("이용 기간 종료 예고 실패 userId={}", u.getId(), e);
			}
		}
	}

	void stopEnded(LocalDate today) {
		List<Long[]> rows = queryFactory.select(instance.id, user.id)
				.from(instance).join(instance.user, user)
				.where(user.accessUntil.lt(today), instance.status.in(InstanceStatus.ACTIVE))
				.fetch().stream().map(t -> new Long[] { t.get(instance.id), t.get(user.id) }).toList();
		for (Long[] row : rows) {
			try {
				instanceService.transit(row[0], InstanceTransition.stopping(EndReason.ADMIN_STOP, ENDED_MESSAGE));
				loginSessionService.revokeOthers(row[1], null);
				log.info("이용 기간이 끝나 인스턴스 중지 instanceId={} userId={}", row[0], row[1]);
			} catch (RuntimeException e) {
				// 한 건이 실패해도 나머지는 멈춘다. 실패한 건은 다음 실행에서 다시 시도한다
				log.warn("이용 기간이 끝난 인스턴스 중지 실패 instanceId={} userId={}", row[0], row[1], e);
			}
		}
	}
}
