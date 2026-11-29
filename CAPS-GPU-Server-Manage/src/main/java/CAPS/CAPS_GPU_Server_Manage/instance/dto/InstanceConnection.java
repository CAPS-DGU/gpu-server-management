package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 접속 주소와 접속 명령 템플릿은 서버 설정값(app.access)이고, 웹 도구의 주소는 접속 이름으로 정해진다. */
@Schema(description = """
		실행 중인 인스턴스에 접속하는 방법. `sshCommand`는 접속 명령, `sshConfig`는 `~/.ssh/config`에 추가할 설정 예시, `scpExample`은 파일 복사 명령 예시다.
		웹 도구의 주소(`jupyterUrl`, `tensorboardUrl`)는 꺼져 있는 도구의 것도 포함하므로, 켜져 있는지는 `tools`로 확인한다.
		웹 도구 주소의 형식은 임시다. 웹 도구에 외부에서 접속하는 방식이 정해지면 바뀔 수 있다.""")
public record InstanceConnection(String sshCommand, String sshConfig, String scpExample, String jupyterUrl,
		String tensorboardUrl) {

	public static InstanceConnection of(String sshCommand, String host, String sshUsername, String jupyterToken) {
		String web = "https://" + sshUsername + "." + host;
		return new InstanceConnection(sshCommand,
				"Host gpu\n  HostName " + host + "\n  User " + sshUsername + "\n  IdentityFile ~/.ssh/id_ed25519",
				"scp results.csv " + sshUsername + "@" + host + ":~/",
				web + "/?token=" + jupyterToken,
				web + "/tb/?token=" + jupyterToken);
	}
}
