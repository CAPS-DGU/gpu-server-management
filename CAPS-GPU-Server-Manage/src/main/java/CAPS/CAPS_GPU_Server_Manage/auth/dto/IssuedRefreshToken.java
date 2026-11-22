package CAPS.CAPS_GPU_Server_Manage.auth.dto;

/** 새로 발급한 리프레시 토큰. 원문은 발급할 때만 존재하고 쿠키로 전달된다. */
public record IssuedRefreshToken(Long id, String rawToken) {
}
