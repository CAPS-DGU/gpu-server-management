package CAPS.CAPS_GPU_Server_Manage.global.security;

/**
 * 장비별 토큰으로 인증한 Runner. 컨트롤러에서 @AuthenticationPrincipal로 받는다.
 * 이 Runner는 자기 장비(nodeId)와 자기 장비에 배치된 인스턴스만 보고할 수 있다.
 */
public record RunnerNode(Long nodeId) {
}
