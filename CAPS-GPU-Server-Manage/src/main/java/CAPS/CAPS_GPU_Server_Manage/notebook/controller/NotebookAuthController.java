package CAPS.CAPS_GPU_Server_Manage.notebook.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.notebook.service.NotebookService;
import CAPS.CAPS_GPU_Server_Manage.notebook.service.NotebookService.Decision;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 노트북 호스트의 프록시(Caddy forward_auth)가 요청마다 부르는 인증. 게이트웨이 토큰으로 호출한다. */
@Tag(name = ApiTags.GATEWAY)
@RestController
@RequestMapping("/internal/gateway")
@RequiredArgsConstructor
public class NotebookAuthController {

	public static final String UPSTREAM = "X-Nb-Upstream";
	public static final String TOKEN = "X-Nb-Token";

	private final NotebookService notebookService;

	@Operation(operationId = "notebookAuth", summary = "노트북 요청 인증", description = """
			노트북 호스트에 온 요청 하나를 판정한다. 프록시는 원래 요청의 경로와 쿼리를 `X-Forwarded-Uri`로, 쿠키를 `Cookie`로 넘긴다.

			- 허용: `200`과 `X-Nb-Upstream`(보낼 곳, EC2 루프백의 노트북 터널), `X-Nb-Token`(Jupyter 토큰). 프록시는 토큰을 `Authorization` 헤더로 붙여 보내며 브라우저에는 주지 않는다.
			- 입장권(`?ticket=`)으로 들어옴: `302`와 이 인스턴스 경로에만 유효한 세션 쿠키, `Location`은 JupyterLab.
			- 거절: `302`로 콘솔의 인스턴스 화면에 돌려보낸다(세션 없음, 다른 사람의 인스턴스, 실행 중이 아님).""")
	@ApiResponse(responseCode = "200", description = "허용")
	@ApiResponse(responseCode = "302", description = "입장 또는 거절")
	@GetMapping("/notebook-auth")
	public ResponseEntity<Void> authorize(
			@Parameter(description = "원래 요청의 경로와 쿼리") @RequestHeader(value = "X-Forwarded-Uri", required = false) String uri,
			@RequestHeader(value = HttpHeaders.COOKIE, required = false) String cookie) {
		Decision decision = notebookService.authorize(uri, cookie);
		return switch (decision.kind()) {
			case ALLOW -> ResponseEntity.ok()
					.header(UPSTREAM, decision.upstream())
					.header(TOKEN, decision.token())
					.header(HttpHeaders.CACHE_CONTROL, "no-store")
					.build();
			case LOGIN -> ResponseEntity.status(HttpStatus.FOUND)
					.header(HttpHeaders.LOCATION, decision.location())
					.header(HttpHeaders.SET_COOKIE, decision.setCookie())
					.header(HttpHeaders.CACHE_CONTROL, "no-store")
					.build();
			case DENY -> ResponseEntity.status(HttpStatus.FOUND)
					.header(HttpHeaders.LOCATION, notebookService.consoleUrl(decision.instanceId()))
					.header(HttpHeaders.CACHE_CONTROL, "no-store")
					.build();
		};
	}
}
