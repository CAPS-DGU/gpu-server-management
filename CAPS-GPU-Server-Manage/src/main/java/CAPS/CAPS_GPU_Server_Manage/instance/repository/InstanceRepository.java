package CAPS.CAPS_GPU_Server_Manage.instance.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import jakarta.persistence.LockModeType;

/** 저장과 잠금은 Spring Data가, 목록과 조건이 붙는 조회는 InstanceRepositoryCustom이 담당한다. */
public interface InstanceRepository extends JpaRepository<Instance, Long>, InstanceRepositoryCustom {

	/**
	 * 인스턴스 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 인스턴스의 상태를 바꾸는 다른 요청은 여기서 기다린다.
	 * 종료 요청과 Runner의 보고가 겹쳐도 하나씩 순서대로 처리되며, 뒤에 온 쪽은 앞의 결과를 기준으로 판정한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Instance> findWithLockById(Long id);
}
