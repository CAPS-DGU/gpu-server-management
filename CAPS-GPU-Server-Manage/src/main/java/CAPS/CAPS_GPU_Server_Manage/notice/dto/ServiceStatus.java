package CAPS.CAPS_GPU_Server_Manage.notice.dto;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		서비스 상태. 로그인하지 않아도 볼 수 있다. `servers`는 인스턴스를 받는(운영 중, 점검 모드) GPU 서버의 수로,
		서버 이름이나 주소는 담지 않는다. `notices`는 지금 보이는 공지(진행 중인 장애, 7일 안의 점검, 게시 중인 안내).""")
public record ServiceStatus(Instant generatedAt, Servers servers, List<NoticeResponse> notices) {

	@Schema(description = """
			`total`: 운영 중이거나 점검 모드인 서버, `online`: 그중 보고가 들어오는 서버, `maintenance`: 점검 모드(새 인스턴스를 받지 않음),
			`offlineSince`: 보고가 끊긴 서버 중 가장 먼저 끊긴 서버의 마지막 보고 시각(모두 온라인이면 null)""")
	public record Servers(int total, int online, int maintenance, Instant offlineSince) {
	}
}
