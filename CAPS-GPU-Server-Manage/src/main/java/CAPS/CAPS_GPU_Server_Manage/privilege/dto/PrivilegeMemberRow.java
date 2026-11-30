package CAPS.CAPS_GPU_Server_Manage.privilege.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "혜택을 받는 사람")
public record PrivilegeMemberRow(Long userId, String studentNo, String name, UserStatus status) {

	public static PrivilegeMemberRow of(User u) {
		return new PrivilegeMemberRow(u.getId(), u.getStudentNo(), u.getName(), u.getStatus());
	}
}
