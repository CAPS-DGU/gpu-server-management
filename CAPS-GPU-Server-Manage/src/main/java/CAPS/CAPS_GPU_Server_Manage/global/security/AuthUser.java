package CAPS.CAPS_GPU_Server_Manage.global.security;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;

/**
 * 인증을 통과한 요청의 사용자. 컨트롤러에서 @AuthenticationPrincipal로 받는다.
 * sessionId는 이 로그인에 연결된 리프레시 토큰의 id다.
 */
public record AuthUser(Long userId, String studentNo, Role role, Long sessionId) {
}
