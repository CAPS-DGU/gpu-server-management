package CAPS.CAPS_GPU_Server_Manage.auth.dto;

/** 새로 발급한 리프레시 토큰. 원문은 이 순간에만 있고 쿠키로 나간다. */
public record IssuedRefreshToken(Long id, String rawToken) {
}
