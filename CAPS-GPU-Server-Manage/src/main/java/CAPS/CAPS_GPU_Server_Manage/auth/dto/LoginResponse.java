package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSummary;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		로그인 응답. `expiresIn`은 액세스 토큰의 유효 시간(초)이다.""")
public record LoginResponse(String accessToken, long expiresIn, UserSummary user) {
}
