package CAPS.CAPS_GPU_Server_Manage.user.repository;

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
}
