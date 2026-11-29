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
 * QueryDSL로 작성하는 이벤트 쿼리.
 * 스케줄 작업이 판정에 사용하는 장비, 사용자, 인스턴스의 값은 읽기 전용이라 각 도메인의 테이블을 여기서 직접 조회한다.
 */
public interface EventRepositoryCustom {

	/** 관리자의 이벤트 피드. 최신순이고 장비, 인스턴스, 사용자를 함께 조회한다. */
	Page<Event> search(EventSearchCondition condition, Pageable pageable);

	/** userId 사용자의 알림. 최신순이고 인스턴스를 함께 조회한다. after가 있으면 after보다 뒤에 생긴 알림만 조회한다. */
	Page<Event> findNotifications(Long userId, Instant after, Pageable pageable);

	/** userId 사용자의 알림 수. after가 있으면 after보다 뒤에 생긴 알림만 센다(읽지 않은 알림 수). */
	long countNotifications(Long userId, Instant after);

	/** userId 사용자가 알림을 마지막으로 모두 읽은 시각. 읽은 적이 없으면 null이다. */
	Instant findNotificationsReadAt(Long userId);

	/** 보고 끊김 감시 대상 장비: 운영 전, 정상, 비우는 중인 것 */
	List<Node> findWatchedNodes();

	/** 장비 id별로 마지막으로 남긴 보고 끊김 또는 재개 이벤트의 종류. 그런 이벤트가 없는 장비는 포함되지 않는다. */
	Map<Long, EventType> findLatestHeartbeatEventTypes();

	/** 과금 중인 인스턴스 하나와 소유자 */
	record ChargingUser(User user, Charging charging) {
	}

	/** 과금 중인(실행을 시작했고 아직 끝나지 않은) 모든 인스턴스를 소유자와 함께 조회한다. */
	List<ChargingUser> findCharging();

	/** userIds 중 after보다 뒤에 type 종류의 알림을 이미 받은 사용자의 id */
	Set<Long> findUserIdsNotifiedAfter(EventType type, Instant after, Collection<Long> userIds);
}
