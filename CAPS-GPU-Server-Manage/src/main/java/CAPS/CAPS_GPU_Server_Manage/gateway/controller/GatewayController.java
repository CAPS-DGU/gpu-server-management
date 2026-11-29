package CAPS.CAPS_GPU_Server_Manage.gateway.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.gateway.dto.GatewayRoutes;
import CAPS.CAPS_GPU_Server_Manage.gateway.service.GatewayService;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** SSH 게이트웨이가 접속 경로를 조회하는 API. 게이트웨이 토큰으로 호출한다. */
@Tag(name = ApiTags.GATEWAY)
@RestController
@RequestMapping("/internal/gateway")
@RequiredArgsConstructor
public class GatewayController {

	private final GatewayService gatewayService;

	@Operation(operationId = "gatewayRoutes", summary = "SSH 접속 경로 조회", description = """
			실행 중인 인스턴스의 접속 이름, 터널 포트, 소유자의 SSH 공개 키를 모두 반환한다. 게이트웨이는 이 목록으로 설정 전체를 다시 만든다.""")
	@GetMapping("/routes")
	public GatewayRoutes routes() {
		return gatewayService.routes();
	}
}
