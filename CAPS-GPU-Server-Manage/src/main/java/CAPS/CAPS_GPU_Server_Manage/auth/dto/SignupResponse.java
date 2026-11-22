package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;

/** POST /auth/signup 응답. 승인 대기 계정이 생성되었다는 것만 알리고 토큰은 발급하지 않는다. */
public record SignupResponse(Long id, String studentNo, String name, UserStatus status) {

	public static SignupResponse from(User user) {
		return new SignupResponse(user.getId(), user.getStudentNo(), user.getName(), user.getStatus());
	}
}
