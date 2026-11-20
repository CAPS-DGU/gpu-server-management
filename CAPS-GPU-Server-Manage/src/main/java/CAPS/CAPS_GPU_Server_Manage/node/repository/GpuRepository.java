package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import jakarta.persistence.LockModeType;

/** 잠금은 Spring Data가, 장비·모델을 함께 읽는 목록과 일괄 삭제는 GpuRepositoryCustom이 맡는다. */
public interface GpuRepository extends JpaRepository<Gpu, Long>, GpuRepositoryCustom {

	/**
	 * 그 카드의 행을 잠그고 읽는다. 트랜잭션이 끝날 때까지 같은 카드를 나누는 다른 요청은 여기서 기다린다.
	 * 들어가는지 확인하고 저장하는 사이에 그 카드의 계획이 바뀌지 않게 한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Gpu> findWithLockById(Long id);
}
