package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import jakarta.persistence.LockModeType;

/** 단건 조회와 잠금은 Spring Data가, 목록과 자리 집계는 NodeRepositoryCustom이 담당한다. */
public interface NodeRepository extends JpaRepository<Node, Long>, NodeRepositoryCustom {

	/**
	 * 장비 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 장비의 상태를 바꾸는 다른 요청은 여기서 기다린다.
	 * 운영 시작과 재측정처럼 상태를 확인하고 바꾸는 요청이 겹치지 않게 한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Node> findWithLockById(Long id);

	/** 이름을 정할 때, 자기 자신을 제외한 다른 장비가 같은 이름을 사용하고 있는지 */
	boolean existsByNameAndIdNot(String name, Long id);
}
