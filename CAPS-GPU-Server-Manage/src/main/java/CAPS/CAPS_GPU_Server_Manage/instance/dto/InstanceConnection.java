package CAPS.CAPS_GPU_Server_Manage.instance.dto;

/**
 * 실행 중인 인스턴스에 접속하는 방법(API 명세서 5.6의 connection). 접속 주소와 접속 명령 템플릿은 서버 설정값이다.
 * 웹 도구의 주소는 접속 이름으로 정해지고, 꺼져 있는 도구의 주소도 포함한다(켜져 있는지는 tools로 확인한다).
 * 웹 도구 주소의 형식은 접근 계층이 정해지는 단계에서 확정한다.
 */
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
