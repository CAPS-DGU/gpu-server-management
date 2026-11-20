package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import jakarta.persistence.LockModeType;

/** 저장과 이름 중복 확인, 잠금은 Spring Data가, 목록의 순서와 여러 줄 잠금은 TierRepositoryCustom이 맡는다. */
public interface TierRepository extends JpaRepository<Tier, Long>, TierRepositoryCustom {

	boolean existsByName(String name);

	/** 이름을 고칠 때, 자기 자신을 뺀 다른 티어가 그 이름을 쓰고 있는지 */
	boolean existsByNameAndIdNot(String name, Long id);

	/**
	 * 그 티어의 행을 잠그고 읽는다. 트랜잭션이 끝날 때까지 같은 티어를 고치는 요청과,
	 * 이 티어의 자리를 카드에 두려는 요청(findAllWithShareLock)은 여기서 기다린다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Tier> findWithLockById(Long id);
}
