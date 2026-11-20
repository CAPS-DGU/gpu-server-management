package CAPS.CAPS_GPU_Server_Manage.instance.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceScope;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSearchCondition;

/** QueryDSL로 쓰는 인스턴스 쿼리 */
public interface InstanceRepositoryCustom {

	/** 그 사용자의 활성 인스턴스 수. 동시 인스턴스 상한을 볼 때 쓴다 */
	long countActiveByUserId(Long userId);

	/** 그 접속 이름을 쓰는 활성 인스턴스가 있는지 */
	boolean existsActiveBySshUsername(String sshUsername);

	/** 내 인스턴스 목록. 최신순이고 티어를 함께 읽는다. */
	Page<Instance> findOwned(Long userId, InstanceScope scope, Pageable pageable);

	/** 상세에 쓰는 한 건. 소유자·티어·이미지를 함께 읽는다. */
	Optional<Instance> findDetailById(Long instanceId);

	/** 관리자의 인스턴스 목록. 최신순이고 소유자·티어·놓인 카드와 장비를 함께 읽는다. */
	Page<Instance> search(InstanceSearchCondition condition, Pageable pageable);

	/**
	 * 그 시각보다 먼저 요청됐는데 아직 어느 카드에도 놓이지 않은 활성 인스턴스의 id. Runner가 가져가지 않은 요청이다.
	 * 접수 상태(REQUESTED)인 것과, 놓이기 전에 종료를 누른 것(STOPPING)이 들어 있다.
	 */
	List<Long> findUnansweredIds(Instant createdBefore);
}
