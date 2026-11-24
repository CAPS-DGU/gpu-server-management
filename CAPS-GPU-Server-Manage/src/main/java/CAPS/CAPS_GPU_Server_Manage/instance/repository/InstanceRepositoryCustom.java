package CAPS.CAPS_GPU_Server_Manage.instance.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceScope;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSearchCondition;

/** QueryDSL로 작성하는 인스턴스 쿼리 */
public interface InstanceRepositoryCustom {

	/** userId 사용자의 활성 인스턴스 수. 사용자의 동시 인스턴스 상한을 확인할 때 사용한다 */
	long countActiveByUserId(Long userId);

	/** sshUsername을 접속 이름으로 사용하는 활성 인스턴스가 있는지 */
	boolean existsActiveBySshUsername(String sshUsername);

	/** 내 인스턴스 목록. 최신순이고 티어를 함께 조회한다. */
	Page<Instance> findOwned(Long userId, InstanceScope scope, Pageable pageable);

	/** 상세 조회에 사용하는 한 건. 소유자, 티어, 이미지를 함께 조회한다. */
	Optional<Instance> findDetailById(Long instanceId);

	/** 관리자의 인스턴스 목록. 최신순이고 소유자, 티어, 배치된 카드와 장비를 함께 조회한다. */
	Page<Instance> search(InstanceSearchCondition condition, Pageable pageable);

	/**
	 * createdBefore보다 먼저 요청됐는데 아직 어느 카드에도 배치되지 않은 활성 인스턴스의 id. Runner가 가져가지 않은 요청이다.
	 * 접수 상태(REQUESTED)인 인스턴스와 배치 전에 종료를 요청한 인스턴스(STOPPING)가 포함된다.
	 */
	List<Long> findUnansweredIds(Instant createdBefore);
}
