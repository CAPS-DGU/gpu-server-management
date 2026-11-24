package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import jakarta.persistence.LockModeType;

/** QueryDSL로 작성한 쿼리는 TierRepositoryCustom에 있다. */
public interface TierRepository extends JpaRepository<Tier, Long>, TierRepositoryCustom {

	boolean existsByName(String name);

	/** 이름을 수정할 때, 자기 자신을 제외한 다른 티어가 같은 이름을 사용하고 있는지 */
	boolean existsByNameAndIdNot(String name, Long id);

	/**
	 * 티어 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 티어를 수정하는 다른 요청은 여기서,
	 * 이 티어의 자리를 카드에 지정하려는 요청은 findAllWithShareLock에서 기다린다.
	 * 자리를 지정하는 요청이 먼저 잠갔으면 수정 요청이 여기서 기다린다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Tier> findWithLockById(Long id);
}
