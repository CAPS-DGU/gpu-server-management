package CAPS.CAPS_GPU_Server_Manage.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		비밀번호 초기화 응답. 임시 비밀번호는 이 응답에서만 확인할 수 있다.""")
public record ResetPasswordResponse(String temporaryPassword) {
}
