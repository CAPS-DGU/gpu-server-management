package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 접속 주소와 접속 명령 템플릿은 서버 설정값(app.access)이고, 웹 도구의 주소는 노트북 호스트(app.notebook.host)와 인스턴스 id로 정해진다. */
@Schema(description = """
		실행 중인 인스턴스에 접속하는 방법. `sshCommand`는 접속 명령, `sshConfig`는 `~/.ssh/config`에 추가할 설정 예시, `scpExample`은 파일 복사 명령 예시다.
		`jupyterUrl`은 노트북 프록시에서 이 인스턴스의 JupyterLab 주소, `tensorboardUrl`은 그 안의 TensorBoard 주소(`proxy/6006/`)다.
		두 주소에는 토큰이 없다. 브라우저로 열려면 먼저 `POST /api/v1/instances/{id}/notebook`으로 일회용 입장권이 붙은 주소를 받는다.
		노트북이 없는 인스턴스이거나 서버에 노트북 기능을 설정하지 않았으면 두 주소는 `null`이다.""")
public record InstanceConnection(String sshCommand, String sshConfig, String scpExample, String jupyterUrl,
		String tensorboardUrl) {

	/** notebookUrl은 노트북 주소(끝이 /), 노트북이 없으면 null */
	public static InstanceConnection of(String sshCommand, String host, String sshUsername, String notebookUrl) {
		return new InstanceConnection(sshCommand,
				"Host gpu\n  HostName " + host + "\n  User " + sshUsername + "\n  IdentityFile ~/.ssh/id_ed25519",
				"scp results.csv " + sshUsername + "@" + host + ":~/",
				notebookUrl,
				notebookUrl == null ? null : notebookUrl + "proxy/6006/");
	}
}
