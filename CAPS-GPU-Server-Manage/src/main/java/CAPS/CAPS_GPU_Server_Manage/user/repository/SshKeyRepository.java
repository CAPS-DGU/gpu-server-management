package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;

/** 목록, 개수, 중복 확인은 Spring Data가, 내 키만 삭제하는 쿼리는 SshKeyRepositoryCustom이 담당한다. */
public interface SshKeyRepository extends JpaRepository<SshKey, Long>, SshKeyRepositoryCustom {

	/** 등록한 순서대로 */
	List<SshKey> findByUserIdOrderByIdAsc(Long userId);

	long countByUserId(Long userId);

	/** 여러 사용자의 키를 한 번에 조회한다(Runner 동기화). 사용자별, 등록한 순서대로 */
	List<SshKey> findByUserIdInOrderByUserIdAscIdAsc(Collection<Long> userIds);

	boolean existsByUserIdAndFingerprint(Long userId, String fingerprint);
}
