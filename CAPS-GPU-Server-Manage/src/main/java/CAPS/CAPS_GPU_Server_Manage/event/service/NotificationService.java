package CAPS.CAPS_GPU_Server_Manage.event.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.event.dto.NotificationPage;
import CAPS.CAPS_GPU_Server_Manage.event.dto.NotificationRow;
import CAPS.CAPS_GPU_Server_Manage.event.repository.EventRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;

/**
 * 내 알림: 목록과 모두 읽음 처리. 알림은 대상 사용자가 나인 이벤트다.
 * 읽지 않은 알림은 알림을 마지막으로 모두 읽은 시각(users.notifications_read_at)보다 뒤에 생긴 것이고, 읽은 적이 없으면 전부다.
 * 읽은 시각은 계정의 값이라 user 도메인의 Service로 기록한다.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

	private final EventRepository eventRepository;
	private final UserService userService;
	private final Clock clock;

	/** 내 알림. 최신순이고, unreadOnly가 true면 읽지 않은 알림만 반환한다. unreadCount는 필터링 여부와 상관없이 읽지 않은 알림의 수다. */
	@Transactional(readOnly = true)
	public NotificationPage list(Long userId, boolean unreadOnly, Pageable pageable) {
		Instant readAt = eventRepository.findNotificationsReadAt(userId);
		long unreadCount = eventRepository.countNotifications(userId, readAt);
		return NotificationPage.of(unreadCount,
				eventRepository.findNotifications(userId, unreadOnly ? readAt : null, pageable)
						.map(event -> NotificationRow.of(event,
								readAt == null || event.getCreatedAt().isAfter(readAt))));
	}

	/** 지금까지의 알림을 모두 읽음으로 처리한다. 알림 화면이 열릴 때마다 호출된다. */
	@Transactional
	public void markAllRead(Long userId) {
		userService.markNotificationsRead(userId, clock.instant());
	}
}
