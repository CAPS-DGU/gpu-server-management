package CAPS.CAPS_GPU_Server_Manage.notice.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.ServiceStatus;
import CAPS.CAPS_GPU_Server_Manage.notice.service.NoticeService;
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

	@Operation(operationId = "getServiceStatus", summary = "서비스 상태와 공지", description = """
			GPU 서버가 몇 대 응답하는지와 지금 보이는 공지(장애, 점검, 안내)를 돌려준다. 로그인 화면에서도 쓰므로 토큰 없이 호출한다.""")
	@SecurityRequirements
	@GetMapping("/api/v1/status")
	public ServiceStatus status() {
		return noticeService.status();
	}
}
