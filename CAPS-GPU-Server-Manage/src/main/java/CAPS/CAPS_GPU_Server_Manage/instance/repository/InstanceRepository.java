package CAPS.CAPS_GPU_Server_Manage.instance.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import jakarta.persistence.LockModeType;

/** 저장과 잠금은 Spring Data가, 목록과 조건이 붙는 조회는 InstanceRepositoryCustom이 담당한다. */
public interface InstanceRepository extends JpaRepository<Instance, Long>, InstanceRepositoryCustom {

	/**
	 * 인스턴스 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 인스턴스의 상태를 바꾸는 다른 요청은 여기서 기다린다.
	 * 종료 요청과 Runner의 보고가 겹쳐도 하나씩 순서대로 처리되며, 뒤에 온 쪽은 앞의 결과를 기준으로 판정한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Instance> findWithLockById(Long id);

	@Query("select i from Instance i where i.gpu.node.id = :nodeId and i.status in :statuses")
	List<Instance> findOnNodeWithStatus(Long nodeId, Collection<InstanceStatus> statuses);

	List<Instance> findAllByStatus(InstanceStatus status);

	/** 이 접속 이름으로 가장 최근에 만든 인스턴스. 없으면 null */
	@Query("select max(i.id) from Instance i where i.sshUsername = :name")
	Long findLatestIdBySshUsername(String name);

	List<Instance> findByUserIdAndStatusIn(Long userId, Collection<InstanceStatus> statuses);

	/**
	 * 한 사용자의 인스턴스 기록을 모두 지운다. 계정을 삭제할 때만 쓰고, 활성 인스턴스가 없을 때만 호출한다.
	 * 인스턴스를 참조하는 원장 항목과 이벤트를 먼저 지워야 한다. 카드 배정과 장애 기록의 연결은 DB가 함께 지운다(ON DELETE CASCADE)
	 */
	@org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
	@Query("delete from Instance i where i.user.id = :userId")
	int deleteByUserId(@org.springframework.data.repository.query.Param("userId") Long userId);

	/** 자신의 크레딧에서 내는 과금 중인(실행을 시작했고 아직 끝나지 않은, 요율이 0보다 큰) 인스턴스가 있는 사용자의 id */
	@Query("""
			select distinct i.user.id from Instance i
			where i.startedAt is not null and i.endedAt is null and i.creditPerHour > 0 and i.paidLab is null""")
	List<Long> findUserIdsCharging();

	/** 연구실이 내는 과금 중인 인스턴스가 있는 연구실의 id */
	@Query("""
			select distinct i.paidLab.id from Instance i
			where i.startedAt is not null and i.endedAt is null and i.creditPerHour > 0 and i.paidLab is not null""")
	List<Long> findLabIdsCharging();

	/** labId 연구실이 내는 인스턴스 중 상태가 statuses인 것. 소유자를 함께 조회한다 */
	@Query("select i from Instance i join fetch i.user where i.paidLab.id = :labId and i.status in :statuses order by i.id")
	List<Instance> findPaidByLab(Long labId, Collection<InstanceStatus> statuses);

	/** 연구실이 내는 기한(pay_ends_at)이 지난 인스턴스 중 상태가 statuses인 것의 id */
	@Query("select i.id from Instance i where i.payEndsAt <= :now and i.status in :statuses order by i.id")
	List<Long> findIdsPayEnded(java.time.Instant now, Collection<InstanceStatus> statuses);

	/** 장비에 배치된 활성 인스턴스 */
	default List<Instance> findActiveOnNode(Long nodeId) {
		return findOnNodeWithStatus(nodeId, InstanceStatus.ACTIVE);
	}

	/** 사용자, 장비와 함께 조회한다(끊김 요약) */
	@Query("select i from Instance i join fetch i.user left join fetch i.gpu g left join fetch g.node where i.id in :ids")
	List<Instance> findWithUserByIdIn(Collection<Long> ids);
}
