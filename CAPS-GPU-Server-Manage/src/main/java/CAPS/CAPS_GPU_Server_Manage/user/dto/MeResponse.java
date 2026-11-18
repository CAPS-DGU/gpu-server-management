package CAPS.CAPS_GPU_Server_Manage.user.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

/** GET /users/me 응답 */
public record MeResponse(Long id, String studentNo, String name, Role role, LabRef lab, boolean mustChangePassword,
		int sshKeyCount, int unreadNotifications, Instant createdAt) {

	public static MeResponse of(User user, int sshKeyCount, int unreadNotifications) {
		return new MeResponse(user.getId(), user.getStudentNo(), user.getName(), user.getRole(),
				LabRef.from(user.getLab()), user.isMustChangePassword(), sshKeyCount, unreadNotifications,
				user.getCreatedAt());
	}
}
