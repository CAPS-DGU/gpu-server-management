package CAPS.CAPS_GPU_Server_Manage.twofactor.domain;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RecoveryCodeRepository extends JpaRepository<RecoveryCode, Long> {

	Optional<RecoveryCode> findFirstByUserIdAndCodeHashAndUsedAtIsNull(Long userId, String codeHash);

	long countByUserIdAndUsedAtIsNull(Long userId);

	List<RecoveryCode> findByUserId(Long userId);

	@Modifying
	@Query("delete from RecoveryCode c where c.user.id = :userId")
	void deleteByUserId(Long userId);
}
