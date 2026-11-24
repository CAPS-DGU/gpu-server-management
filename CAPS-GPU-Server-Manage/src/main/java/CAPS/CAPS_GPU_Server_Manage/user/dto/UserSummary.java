package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		로그인 응답에 포함되는 사용자 정보. `lab`은 소속 연구실이며 없으면 `null`이다.""")
public record UserSummary(Long id, String studentNo, String name, Role role, LabRef lab, boolean mustChangePassword) {

	public static UserSummary from(User user) {
		return new UserSummary(user.getId(), user.getStudentNo(), user.getName(), user.getRole(),
				LabRef.from(user.getLab()), user.isMustChangePassword());
	}
}
