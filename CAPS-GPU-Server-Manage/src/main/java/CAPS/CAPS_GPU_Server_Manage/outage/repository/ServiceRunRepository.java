package CAPS.CAPS_GPU_Server_Manage.outage.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.outage.domain.ServiceRun;

public interface ServiceRunRepository extends JpaRepository<ServiceRun, Long> {

	Optional<ServiceRun> findTopByOrderByIdDesc();

	Optional<ServiceRun> findTopByOrderByIdAsc();

	/** 이 실행 직전의 실행 */
	Optional<ServiceRun> findTopByIdLessThanOrderByIdDesc(Long id);

	/** 시작 시각이 [from, to) 안인 실행(시간순) */
	List<ServiceRun> findByStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtAsc(Instant from, Instant to);

	/** 관리자가 아직 확인하지 않은 최근 실행 */
	List<ServiceRun> findTop20ByAcknowledgedAtIsNullOrderByStartedAtDesc();

	List<ServiceRun> findTop50ByOrderByStartedAtDesc();

	@Modifying
	@Query("update ServiceRun r set r.aliveAt = :now where r.id = :id")
	int touch(Long id, Instant now);

	@Modifying
	@Query("update ServiceRun r set r.stoppedAt = :now, r.aliveAt = :now where r.id = :id")
	int stop(Long id, Instant now);
}
