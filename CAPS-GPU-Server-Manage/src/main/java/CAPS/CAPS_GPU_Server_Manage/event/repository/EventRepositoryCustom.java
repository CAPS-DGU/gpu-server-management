package CAPS.CAPS_GPU_Server_Manage.event.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.dto.EventSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

/**
 * QueryDSL로 쓰는 이벤트 쿼리.
 * 주기 작업이 판정에 쓰는 장비·사용자·인스턴스의 값은 읽기 전용이라 그 도메인의 표를 여기서 바로 읽는다.
 */
public interface EventRepositoryCustom {

	/** 관리자의 이벤트 피드. 최신순이고 장비·인스턴스·사용자를 함께 읽는다. */
	Page<Event> search(EventSearchCondition condition, Pageable pageable);

	/** 그 사용자의 알림. 최신순이고 인스턴스를 함께 읽는다. after를 주면 그 시각보다 뒤에 생긴 것만 읽는다. */
	Page<Event> findNotifications(Long userId, Instant after, Pageable pageable);

	/** 그 사용자의 알림 수. after를 주면 그 시각보다 뒤에 생긴 것만 센다(읽지 않은 알림 수). */
	long countNotifications(Long userId, Instant after);

	/** 그 사용자가 알림을 마지막으로 모두 읽은 시각. 읽은 적이 없으면 null이다. */
	Instant findNotificationsReadAt(Long userId);

	/** 보고가 끊겼는지 지켜보는 장비: 운영 전, 정상, 비우는 중인 것 */
	List<Node> findWatchedNodes();

	/** 장비 id마다 그 장비에 마지막으로 남긴 보고 끊김·재개 이벤트의 종류. 그런 이벤트가 없는 장비는 들어 있지 않다. */
	Map<Long, EventType> findLatestHeartbeatEventTypes();

	/** 과금 중인 인스턴스 하나와 그 소유자 */
	record ChargingUser(User user, Charging charging) {
	}

	/** 과금 중인(실행을 시작했고 아직 끝나지 않은) 모든 인스턴스를 소유자와 함께 읽는다. */
	List<ChargingUser> findCharging();

	/** 그 사용자들 가운데 그 시각 뒤에 그 종류의 알림을 이미 받은 사용자의 id */
	Set<Long> findUserIdsNotifiedAfter(EventType type, Instant after, Collection<Long> userIds);
}
