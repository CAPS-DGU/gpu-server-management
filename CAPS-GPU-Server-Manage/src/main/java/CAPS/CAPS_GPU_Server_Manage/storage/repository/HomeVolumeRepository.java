package CAPS.CAPS_GPU_Server_Manage.storage.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import CAPS.CAPS_GPU_Server_Manage.storage.domain.HomeVolume;
import jakarta.persistence.LockModeType;

/**
 * 사용자 홈. instance는 다른 도메인의 테이블이지만, "이 홈을 쓰는 활성 인스턴스가 있는가"는 읽기 전용 조건이라 여기서 직접 확인한다.
 * 활성 인스턴스끼리는 접속 이름이 겹치지 않으므로(부분 유니크 인덱스), 접속 이름이 같은 활성 인스턴스가 곧 이 홈을 쓰는 인스턴스다.
 */
public interface HomeVolumeRepository extends JpaRepository<HomeVolume, String> {

	String NO_ACTIVE_INSTANCE = " not exists (select i.id from Instance i where i.sshUsername = h.sshUsername"
			+ " and i.status in (CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.REQUESTED,"
			+ " CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.PROVISIONING,"
			+ " CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.RUNNING,"
			+ " CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.STOPPING))";

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<HomeVolume> findWithLockBySshUsername(String sshUsername);

	/** 사용자의 홈(지운 것 제외). 최근에 쓴 것부터 */
	@Query("select h from HomeVolume h where h.user.id = :userId and h.deletedAt is null order by h.lastUsedAt desc nulls last")
	List<HomeVolume> findLiveByUserId(@Param("userId") Long userId);

	/** 사용자의 홈 전부(지운 것 포함). 계정을 삭제할 때 쓴다 */
	@Query("select h from HomeVolume h where h.user.id = :userId")
	List<HomeVolume> findAllByUserId(@Param("userId") Long userId);

	/** 모든 홈(지운 것 제외)과 소유자. 최근에 쓴 것부터. 계정이 삭제되어 지워지기를 기다리는 홈은 소유자가 없다 */
	@Query("select h from HomeVolume h left join fetch h.user where h.deletedAt is null order by h.lastUsedAt desc nulls last")
	List<HomeVolume> findLiveWithUser();

	/** Runner에 보낼 삭제 목록: 삭제를 요청했고, 아직 지우지 않았고, 쓰는 활성 인스턴스가 없는 홈 */
	@Query("select h.sshUsername from HomeVolume h where h.deleteRequestedAt is not null and h.deletedAt is null and"
			+ NO_ACTIVE_INSTANCE)
	List<String> findNamesToDelete();

	/** 보존 기간이 지난 홈: 지우지 않았고, 삭제 요청도 없고, 마지막 사용이 기준보다 오래됐고, 쓰는 활성 인스턴스가 없다 */
	@Query("select h from HomeVolume h where h.deletedAt is null and h.deleteRequestedAt is null"
			+ " and coalesce(h.lastUsedAt, h.createdAt) < :before and" + NO_ACTIVE_INSTANCE)
	List<HomeVolume> findExpired(@Param("before") Instant before);

	@Query("select count(i) > 0 from Instance i where i.sshUsername = :name and i.status in"
			+ " (CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.REQUESTED,"
			+ " CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.PROVISIONING,"
			+ " CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.RUNNING,"
			+ " CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.STOPPING)")
	boolean hasActiveInstance(@Param("name") String sshUsername);
}
