package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade;

public interface GpuGradeRepository extends JpaRepository<GpuGrade, Long> {

	List<GpuGrade> findAllByOrderByRankAscNameAsc();

	boolean existsByName(String name);

	boolean existsByNameAndIdNot(String name, Long id);

	/** 이 등급을 쓰는 크기의 이름 */
	@Query("select t.name from Tier t join t.grades g where g.id = :gradeId order by t.name")
	List<String> findTierNamesUsing(Long gradeId);
}
