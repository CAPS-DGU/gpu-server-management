package CAPS.CAPS_GPU_Server_Manage.outage.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.outage.domain.NodeOutage;

public interface NodeOutageRepository extends JpaRepository<NodeOutage, Long> {

	@Query("select o from NodeOutage o where o.node.id = :nodeId and o.endedAt is null")
	Optional<NodeOutage> findOpen(Long nodeId);

	/** 장비의 끊김 중 [from, to)와 겹치는 것 */
	@Query("""
			select o from NodeOutage o
			where o.node.id = :nodeId and o.startedAt < :to and (o.endedAt is null or o.endedAt > :from)""")
	List<NodeOutage> findOverlapping(Long nodeId, Instant from, Instant to);

	/** 모든 장비의 끊김 중 [from, to)와 겹치는 것(장비를 함께 읽는다) */
	@Query("""
			select o from NodeOutage o join fetch o.node
			where o.startedAt < :to and (o.endedAt is null or o.endedAt > :from)
			order by o.startedAt desc""")
	List<NodeOutage> findAllOverlapping(Instant from, Instant to);

	/** 관리자가 아직 확인하지 않았거나 진행 중인 끊김 */
	@Query("""
			select o from NodeOutage o join fetch o.node
			where o.acknowledgedAt is null or o.endedAt is null
			order by o.startedAt desc""")
	List<NodeOutage> findAttention();

	List<NodeOutage> findTop50ByOrderByStartedAtDesc();
}
