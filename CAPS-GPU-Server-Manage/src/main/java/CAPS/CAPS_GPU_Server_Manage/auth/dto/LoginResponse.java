package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSummary;

/** POST /auth/login 응답. expiresIn은 액세스 토큰의 수명(초)이다. */
public record LoginResponse(String accessToken, long expiresIn, UserSummary user) {
}
