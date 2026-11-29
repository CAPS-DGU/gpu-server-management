package CAPS.CAPS_GPU_Server_Manage.auth.dto;

/** Redis에 저장된 로그인 세션. id는 액세스 토큰의 sid 클레임과 같다. */
public record LoginSession(Long id, Long userId) {
}
