package CAPS.CAPS_GPU_Server_Manage.notice.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.notice.domain.Notice;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

	/** 보일 수 있는 공지 후보(아직 끝나지 않았거나 최근에 해결된 것). 정확한 판정은 Notice.visibleAt이 한다 */
	@Query("""
			select n from Notice n
			where n.startsAt <= :horizon and (n.endsAt is null or n.endsAt > :now)
			  and (n.resolvedAt is null or n.resolvedAt > :resolvedSince)
			order by n.startsAt desc, n.id desc""")
	List<Notice> findCandidates(Instant now, Instant horizon, Instant resolvedSince);

	List<Notice> findTop100ByOrderByStartsAtDescIdDesc();
}
