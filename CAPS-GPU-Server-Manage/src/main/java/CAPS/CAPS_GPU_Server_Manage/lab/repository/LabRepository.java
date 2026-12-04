package CAPS.CAPS_GPU_Server_Manage.lab.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;

/** 저장과 이름 중복 확인은 Spring Data가, 구성원 수 같은 집계를 포함하는 조회는 LabRepositoryCustom이 담당한다. */
public interface LabRepository extends JpaRepository<Lab, Long>, LabRepositoryCustom {

	boolean existsByName(String name);

	/**
	 * 연구실의 행을 잠그고 조회한다. 같은 연구실의 크레딧에서 내는 정산이 겹쳐도 남은 양을 넘겨 쓰지 않게, 정산할 때 사용한다.
	 * 사용자의 행도 잠가야 하면 항상 사용자를 먼저 잠근다(데드락 방지).
	 */
	@org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
	java.util.Optional<Lab> findWithLockById(Long id);

	/** 이름을 수정할 때, 자기 자신을 제외한 다른 연구실이 같은 이름을 사용하고 있는지 */
	boolean existsByNameAndIdNot(String name, Long id);
}
