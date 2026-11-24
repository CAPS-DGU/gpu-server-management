package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSearchCondition;

/** QueryDSL로 작성하는 사용자 쿼리 */
public interface UserRepositoryCustom {

	/**
	 * 관리자의 사용자 목록. 승인 대기 계정이 맨 위에 오고 그다음은 최근 가입순이다.
	 * 응답에 소속이 포함되므로 연구실까지 함께 조회한다.
	 */
	Page<User> search(UserSearchCondition condition, Pageable pageable);

	/** userIds의 사용자별 활성 인스턴스 수. 활성 인스턴스가 없는 사용자는 결과에 포함되지 않는다. */
	Map<Long, Long> countActiveInstancesByUser(Collection<Long> userIds);

	/**
	 * 사용자의 알림 중 after보다 뒤에 생긴 알림의 수(읽지 않은 알림 수). after가 null이면(읽은 적이 없으면) 전부 센다.
	 * 알림 목록의 unreadCount와 같은 조건이다.
	 */
	long countNotificationsAfter(Long userId, Instant after);

	/**
	 * 이미 조회한 계정을 DB에서 다시 조회해 현재 값을 반영한다. 행을 잠근 직후에 호출한다.
	 * 같은 트랜잭션에서 잠그기 전에 계정을 조회했으면, 잠금 조회(findWithLockById)는 행만 잠그고 이미 조회한 값을 그대로 반환하기 때문이다.
	 */
	void reload(User user);
}
