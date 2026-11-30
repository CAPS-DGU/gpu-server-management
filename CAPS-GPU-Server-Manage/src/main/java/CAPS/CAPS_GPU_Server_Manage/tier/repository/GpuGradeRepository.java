package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade;

public interface GpuGradeRepository extends JpaRepository<GpuGrade, Long> {

	List<GpuGrade> findAllByOrderByRankAscNameAsc();

	boolean existsByName(String name);

	boolean existsByNameAndIdNot(String name, Long id);

	/** 이 티어의 선택지 수(꺼진 것 포함) */
	@Query("select count(t) from Tier t where t.grade.id = :gradeId")
	long countOptions(Long gradeId);
}
