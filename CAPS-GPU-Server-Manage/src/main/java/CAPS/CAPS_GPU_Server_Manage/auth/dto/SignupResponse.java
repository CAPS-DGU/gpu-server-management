package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		가입 신청 응답. `status`는 보통 `PENDING`(승인 대기)이고, 학번(과 이름)이 유효한 가입 명단에 있으면 바로 승인되어 `ACTIVE`다.
		그때 `approvedVia`에 명단의 이름이 있다. 토큰은 발급하지 않으므로 화면은 로그인으로 안내한다.""")
public record SignupResponse(Long id, String studentNo, String name, UserStatus status, String approvedVia) {

	public static SignupResponse from(User user, String approvedVia) {
		return new SignupResponse(user.getId(), user.getStudentNo(), user.getName(), user.getStatus(), approvedVia);
	}
}
