package CAPS.CAPS_GPU_Server_Manage.privilege.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.privilege.domain.Privilege;

public interface PrivilegeRepository extends JpaRepository<Privilege, Long> {

	boolean existsByName(String name);

	boolean existsByNameAndIdNot(String name, Long id);

	List<Privilege> findAllByOrderByCreatedAtDescIdDesc();

	/** 사용자가 속한 혜택 중 today에 쓸 수 있는 것(큰 것부터) */
	@Query("""
			select p from Privilege p join p.members m
			where m.id = :userId and (p.endsOn is null or p.endsOn >= :today)
			order by p.monthlyCredits desc, p.id""")
	List<Privilege> findActiveOf(Long userId, LocalDate today);

	/** 사용자들이 속한 혜택: 혜택 id, 이름, 사용자 id. 사용자마다 월 크레딧이 큰 것부터(사용 보고서는 첫 것을 쓴다) */
	@Query("select p.id, p.name, m.id from Privilege p join p.members m where m.id in :userIds order by p.monthlyCredits desc, p.id")
	List<Object[]> findNamesOf(Collection<Long> userIds);

	@Query(value = "select count(*) from privilege_member where privilege_id = :privilegeId", nativeQuery = true)
	long countMembers(Long privilegeId);

	@Query(value = "select exists(select 1 from privilege_member where privilege_id = :privilegeId and user_id = :userId)", nativeQuery = true)
	boolean isMember(Long privilegeId, Long userId);
}
