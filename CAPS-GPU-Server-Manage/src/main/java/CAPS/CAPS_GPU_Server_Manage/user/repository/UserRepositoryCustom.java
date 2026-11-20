package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSearchCondition;

/** QueryDSL로 쓰는 사용자 쿼리 */
public interface UserRepositoryCustom {

	/**
	 * 관리자의 사용자 목록. 승인 대기 계정이 맨 위에 오고 그다음은 최근 가입순이다.
	 * 응답에 소속이 들어가므로 연구실까지 함께 읽는다.
	 */
	Page<User> search(UserSearchCondition condition, Pageable pageable);

	/** 그 사용자들의 활성 인스턴스 수. 활성 인스턴스가 없는 사용자는 들어 있지 않다. */
	Map<Long, Long> countActiveInstancesByUser(Collection<Long> userIds);

	/**
	 * 그 사용자의 알림 가운데 그 시각보다 뒤에 생긴 것의 수(읽지 않은 알림 수). after가 null이면(읽은 적이 없으면) 전부를 센다.
	 * 알림 목록의 unreadCount와 같은 조건이다.
	 */
	long countNotificationsAfter(Long userId, Instant after);

	/**
	 * 이미 읽어 둔 계정을 DB의 지금 값으로 다시 읽는다. 행을 잠근 바로 뒤에 부른다.
	 * 같은 트랜잭션이 잠그기 전에 그 계정을 읽어 두었으면, 잠그는 조회(findWithLockById)는 행만 잠그고 읽어 둔 값을 그대로 돌려주기 때문이다.
	 */
	void reload(User user);
}
