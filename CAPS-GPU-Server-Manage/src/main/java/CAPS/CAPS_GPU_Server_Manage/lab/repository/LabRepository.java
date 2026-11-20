package CAPS.CAPS_GPU_Server_Manage.lab.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;

/** 저장과 이름 중복 확인은 Spring Data가, 구성원 수 같은 집계가 붙는 조회는 LabRepositoryCustom이 맡는다. */
public interface LabRepository extends JpaRepository<Lab, Long>, LabRepositoryCustom {

	boolean existsByName(String name);

	/** 이름을 고칠 때, 자기 자신을 뺀 다른 연구실이 그 이름을 쓰고 있는지 */
	boolean existsByNameAndIdNot(String name, Long id);
}
