package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;

/** 목록, 개수, 중복 확인은 Spring Data가, 내 키만 삭제하는 쿼리는 SshKeyRepositoryCustom이 담당한다. */
public interface SshKeyRepository extends JpaRepository<SshKey, Long>, SshKeyRepositoryCustom {

	/** 등록한 순서대로 */
	List<SshKey> findByUserIdOrderByIdAsc(Long userId);

	long countByUserId(Long userId);

	/** 여러 사용자의 키를 한 번에 조회한다(Runner 동기화). 사용자별, 등록한 순서대로 */
	List<SshKey> findByUserIdInOrderByUserIdAscIdAsc(Collection<Long> userIds);

	boolean existsByUserIdAndFingerprint(Long userId, String fingerprint);

	Optional<SshKey> findByUserIdAndFingerprint(Long userId, String fingerprint);

	/** 접속에 쓸 수 있는 키(사용 기간이 남았거나 기간이 없는 키)만. 사용자별, 등록한 순서대로 */
	@Query("""
			select k from SshKey k
			where k.userId in :userIds and (k.expiresAt is null or k.expiresAt > :now)
			order by k.userId asc, k.id asc""")
	List<SshKey> findUsableByUserIdIn(@Param("userIds") Collection<Long> userIds, @Param("now") Instant now);

	@Query("select count(k) from SshKey k where k.userId = :userId and (k.expiresAt is null or k.expiresAt > :now)")
	long countUsable(@Param("userId") Long userId, @Param("now") Instant now);

	/** 사용 기간이 끝났고 아직 알리지 않은 키 */
	@Query("select k from SshKey k where k.expiresAt <= :now and k.expiryNotifiedAt is null order by k.id asc")
	List<SshKey> findExpiredToNotify(@Param("now") Instant now);

	/** 사용 기간이 until 전에 끝나고 아직 예고하지 않은 키 */
	@Query("""
			select k from SshKey k
			where k.expiresAt > :now and k.expiresAt <= :until and k.expiryWarnedAt is null
			order by k.id asc""")
	List<SshKey> findExpiringToWarn(@Param("now") Instant now, @Param("until") Instant until);

	/** 사용 기간을 끈다 */
	@Modifying
	@Query("update SshKey k set k.expiresAt = null, k.expiryWarnedAt = null, k.expiryNotifiedAt = null")
	int clearExpiry();

	/** 기간이 없던 키에 기간을 주고, 새 기간보다 늦게 끝나는 키는 새 기간에 맞춘다 */
	@Modifying
	@Query("update SshKey k set k.expiresAt = :latest where k.expiresAt is null or k.expiresAt > :latest")
	int capExpiry(@Param("latest") Instant latest);
}
