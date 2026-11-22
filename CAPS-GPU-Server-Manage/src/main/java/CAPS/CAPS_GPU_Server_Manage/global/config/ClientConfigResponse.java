package CAPS.CAPS_GPU_Server_Manage.global.config;

/**
 * GET /config 응답(API 명세서 5.9). 화면에서 사용하는 서버 설정값이다.
 * pushPublicKey는 푸시를 설정하지 않은 서버에서 null이다.
 */
public record ClientConfigResponse(String accessHost, String sshCommandTemplate, int maxActiveInstances,
		String pushPublicKey) {
}
