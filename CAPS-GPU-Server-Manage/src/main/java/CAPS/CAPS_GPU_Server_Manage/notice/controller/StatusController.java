package CAPS.CAPS_GPU_Server_Manage.notice.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.ServiceStatus;
import CAPS.CAPS_GPU_Server_Manage.notice.service.NoticeService;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.StatusHistory;
import CAPS.CAPS_GPU_Server_Manage.outage.service.StatusHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 서비스 상태(로그인 불필요) */
@Tag(name = ApiTags.STATUS)
@RestController
@RequiredArgsConstructor
public class StatusController {

	private final NoticeService noticeService;
	private final StatusHistoryService statusHistoryService;

	@Operation(operationId = "getServiceStatus", summary = "서비스 상태와 공지", description = """
			GPU 서버가 몇 대 응답하는지와 지금 보이는 공지(장애, 점검, 안내)를 돌려준다. 로그인 화면에서도 쓰므로 토큰 없이 호출한다.""")
	@SecurityRequirements
	@GetMapping("/api/v1/status")
	public ServiceStatus status() {
		return noticeService.status();
	}

	@Operation(operationId = "getStatusHistory", summary = "지난 90일 상태", description = """
			웹사이트와 GPU 서버가 날마다 얼마나 멈췄는지와 기간 안의 장애·점검 공지. 토큰 없이 호출할 수 있고,
			로그인한 사용자가 토큰을 보내면 서버별 기록(`servers`)도 돌려준다.""")
	@SecurityRequirements
	@GetMapping("/api/v1/status/history")
	public StatusHistory history(@AuthenticationPrincipal AuthUser user) {
		return statusHistoryService.history(user != null);
	}
}
