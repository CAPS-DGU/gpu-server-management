package CAPS.CAPS_GPU_Server_Manage.lab.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.LabInvitation;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.LabInvitationStatus;

public interface LabInvitationRepository extends JpaRepository<LabInvitation, Long> {

	/** 연구실이 보낸 초대. 최신순이고 초대받은 사람과 초대한 사람을 함께 조회한다 */
	@EntityGraph(attributePaths = { "user", "invitedBy" })
	List<LabInvitation> findByLabIdAndStatusOrderByIdDesc(Long labId, LabInvitationStatus status);

	/** 한 사람이 받은 초대. 최신순이고 연구실과 초대한 사람을 함께 조회한다 */
	@EntityGraph(attributePaths = { "lab", "invitedBy" })
	List<LabInvitation> findByUserIdAndStatusOrderByIdDesc(Long userId, LabInvitationStatus status);

	Optional<LabInvitation> findByLabIdAndUserIdAndStatus(Long labId, Long userId, LabInvitationStatus status);
}
