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

	@Query("select e from RosterEntry e left join fetch e.usedBy where e.roster.id = :rosterId order by e.studentNo")
	List<RosterEntry> findAllByRosterId(Long rosterId);

	/** 사용자마다 활성 인스턴스 수와 since 뒤에 시작한 인스턴스의 실행 시간(초): [userId, active, seconds] */
	@Query(value = """
			SELECT i.user_id,
			       count(*) FILTER (WHERE i.status IN ('REQUESTED', 'PROVISIONING', 'RUNNING', 'STOPPING')),
			       COALESCE(sum(EXTRACT(EPOCH FROM (COALESCE(i.ended_at, now()) - i.started_at)))
			                FILTER (WHERE i.started_at IS NOT NULL AND i.started_at >= :since), 0)
			FROM instance i WHERE i.user_id IN (:userIds) GROUP BY i.user_id""", nativeQuery = true)
	List<Object[]> instanceUsage(Collection<Long> userIds, java.time.Instant since);

	/** 사용자마다 since 뒤에 쓴 크레딧: [userId, credits] */
	@Query(value = """
			SELECT user_id, COALESCE(-sum(amount), 0) FROM credit_transaction
			WHERE type = 'USAGE' AND user_id IN (:userIds) AND created_at >= :since GROUP BY user_id""", nativeQuery = true)
	List<Object[]> creditUsage(Collection<Long> userIds, java.time.Instant since);
}
