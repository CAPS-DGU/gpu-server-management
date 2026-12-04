package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKeyRetired;

public interface SshKeyRetiredRepository extends JpaRepository<SshKeyRetired, Long> {

	Optional<SshKeyRetired> findByUserIdAndFingerprint(Long userId, String fingerprint);

	/** 사용 기간을 끌 때 기록을 모두 지운다 */
	@Modifying
	@Query("delete from SshKeyRetired r")
	int clear();
}
