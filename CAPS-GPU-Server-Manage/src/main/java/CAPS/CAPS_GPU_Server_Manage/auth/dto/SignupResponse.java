package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		가입 신청 응답. `status`는 `PENDING`(승인 대기)이다. 관리자가 승인하면 로그인할 수 있다.
		(신입생처럼 명단이 있는 사람은 관리자가 명단 일괄 처리로 계정을 미리 만든다.) 토큰은 발급하지 않으므로 화면은 로그인으로 안내한다.""")
public record SignupResponse(Long id, String studentNo, String name, UserStatus status) {

	public static SignupResponse from(User user) {
		return new SignupResponse(user.getId(), user.getStudentNo(), user.getName(), user.getStatus());
	}
}
