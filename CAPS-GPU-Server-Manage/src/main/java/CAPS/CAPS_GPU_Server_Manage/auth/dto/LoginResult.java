package CAPS.CAPS_GPU_Server_Manage.auth.dto;

/** 로그인 처리 결과. 본문과, 쿠키로 내보낼 리프레시 토큰 원문 */
public record LoginResult(LoginResponse body, String refreshToken) {
}
