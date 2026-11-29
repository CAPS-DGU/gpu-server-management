package CAPS.CAPS_GPU_Server_Manage.gateway.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		SSH 게이트웨이의 접속 경로 전체. 실행 중이고 터널 포트가 정해진 인스턴스마다 하나다.
		게이트웨이는 사용자가 `ssh {sshUsername}@{접속 주소}`로 들어오면 `authorizedKeys`로 사용자를 확인하고, EC2 루프백의 `tunnelPort`로 보낸다.""")
public record GatewayRoutes(List<Route> routes) {

	@Schema(name = "GatewayRoute", description = "접속 이름 하나의 경로. `authorizedKeys`는 인스턴스 소유자가 등록한 SSH 공개 키다.")
	public record Route(String sshUsername, int tunnelPort, List<String> authorizedKeys) {
	}
}
