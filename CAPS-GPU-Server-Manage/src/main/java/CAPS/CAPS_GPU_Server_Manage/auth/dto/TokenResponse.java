package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		액세스 토큰 재발급 응답. `expiresIn`은 액세스 토큰의 유효 시간(초)이다.""")
public record TokenResponse(String accessToken, long expiresIn) {
}
