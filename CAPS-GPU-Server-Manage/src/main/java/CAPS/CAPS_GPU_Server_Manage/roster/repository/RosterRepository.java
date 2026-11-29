package CAPS.CAPS_GPU_Server_Manage.roster.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.roster.domain.Roster;

public interface RosterRepository extends JpaRepository<Roster, Long> {

	List<Roster> findAllByOrderByCreatedAtDesc();

	/** 명단마다 항목 수와 쓴 항목 수: [rosterId, entries, used] */
	@Query("select e.roster.id, count(e), count(e.usedBy) from RosterEntry e group by e.roster.id")
	List<Object[]> countEntries();
}
