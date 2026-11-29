package CAPS.CAPS_GPU_Server_Manage.global.config;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		화면에서 사용하는 서버 설정값. `accessHost`는 접속 주소, `sshCommandTemplate`은 `{username}`과 `{host}`를 채우기 전의 접속 명령 템플릿이다.
		`maxActiveInstances`는 요청한 사용자의 역할에 적용되는 동시 인스턴스 상한이다. `pushPublicKey`는 푸시를 설정하지 않은 서버에서 `null`이다.
		`supportContact`는 운영진 문의처이며 설정하지 않았으면 `null`이다.
		`notebooksEnabled`는 브라우저에서 JupyterLab을 열 수 있는지다(그러면 SSH 키 없이도 인스턴스를 쓸 수 있다).""")
public record ClientConfigResponse(String accessHost, String sshCommandTemplate, int maxActiveInstances,
		String pushPublicKey, String supportContact, boolean notebooksEnabled) {
}
