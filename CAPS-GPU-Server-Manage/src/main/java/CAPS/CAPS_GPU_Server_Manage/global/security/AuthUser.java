package CAPS.CAPS_GPU_Server_Manage.global.security;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;

/**
 * 인증을 통과한 요청의 사용자. 컨트롤러에서 @AuthenticationPrincipal로 받는다.
 * sessionId는 이 로그인의 세션 id다(Redis에 저장된 로그인 세션).
 */
public record AuthUser(Long userId, String studentNo, Role role, Long sessionId) {
}
