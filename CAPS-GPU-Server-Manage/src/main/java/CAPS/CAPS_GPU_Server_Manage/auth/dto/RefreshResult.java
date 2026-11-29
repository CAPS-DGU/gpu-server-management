package CAPS.CAPS_GPU_Server_Manage.auth.dto;

/** 재발급 처리 결과. 본문과, 쿠키로 전달할 새 리프레시 토큰 원문 */
public record RefreshResult(TokenResponse body, String refreshToken) {
}
