package CAPS.CAPS_GPU_Server_Manage.roster.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.roster.domain.RosterEntry;

public interface RosterEntryRepository extends JpaRepository<RosterEntry, Long> {

	/** 이 학번의 모든 명단 항목, 최근 명단부터 */
	@Query("select e from RosterEntry e join fetch e.roster r where e.studentNo = :studentNo order by r.createdAt desc")
	List<RosterEntry> findByStudentNo(String studentNo);

	@Query("select e from RosterEntry e join fetch e.roster r where e.studentNo in :studentNos order by r.createdAt desc")
	List<RosterEntry> findByStudentNoIn(Collection<String> studentNos);

	@Query(value = "select e from RosterEntry e left join fetch e.usedBy where e.roster.id = :rosterId order by e.studentNo",
			countQuery = "select count(e) from RosterEntry e where e.roster.id = :rosterId")
	Page<RosterEntry> findPageByRosterId(Long rosterId, Pageable pageable);

	List<RosterEntry> findByRosterIdAndUsedByIsNull(Long rosterId);
}
