package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import jakarta.persistence.LockModeType;

/** 저장과 이름 중복 확인, 잠금은 Spring Data가, 목록 정렬과 여러 행 잠금은 TierRepositoryCustom이 담당한다. */
public interface TierRepository extends JpaRepository<Tier, Long>, TierRepositoryCustom {

	boolean existsByName(String name);

	/** 이름을 수정할 때, 자기 자신을 제외한 다른 티어가 같은 이름을 사용하고 있는지 */
	boolean existsByNameAndIdNot(String name, Long id);

	/**
	 * 티어 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 티어를 수정하는 요청과,
	 * 이 티어의 자리를 카드에 두려는 요청(findAllWithShareLock)은 여기서 기다린다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Tier> findWithLockById(Long id);
}
