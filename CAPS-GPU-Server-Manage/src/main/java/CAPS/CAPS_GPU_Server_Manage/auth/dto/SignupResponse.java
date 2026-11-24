package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		가입 신청 응답. `status`는 항상 `PENDING`(승인 대기)이다. 토큰은 발급하지 않는다.""")
public record SignupResponse(Long id, String studentNo, String name, UserStatus status) {

	public static SignupResponse from(User user) {
		return new SignupResponse(user.getId(), user.getStudentNo(), user.getName(), user.getStatus());
	}
}
