package CAPS.CAPS_GPU_Server_Manage.auth.dto;

/** POST /auth/refresh 응답 */
public record TokenResponse(String accessToken, long expiresIn) {
}
