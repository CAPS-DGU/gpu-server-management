package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		가입 승인 요청. 두 필드 모두 생략할 수 있다. 생략한 필드는 계정의 현재 값(가입 직후에는 수강생, 소속 없음)을 유지한다.""")
public record ApproveUserRequest(Role role, Long labId) {
}
