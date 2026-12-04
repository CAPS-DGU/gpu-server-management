package CAPS.CAPS_GPU_Server_Manage.storage.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.storage.dto.HomeResponse;
import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 내 홈 API */
@Tag(name = ApiTags.STORAGE)
@RestController
@RequestMapping("/api/v1/users/me/homes")
@RequiredArgsConstructor
public class HomeController {

	private final HomeService homeService;

	@Operation(operationId = "listMyHomes", summary = "내 홈 목록", description = """
			접속 이름마다 하나씩 있는 홈(NAS에 보관)의 목록이다. 최근에 쓴 것부터 정렬한다.""")
	@GetMapping
	public List<HomeResponse> list(@AuthenticationPrincipal AuthUser me) {
		return homeService.listMine(me.userId());
	}

	@Operation(operationId = "deleteMyHome", summary = "내 홈 삭제", description = """
			홈의 파일을 모두 지우도록 요청한다. 이 홈을 쓰는 인스턴스가 실행 중이면 `409 HOME_IN_USE`, 인스턴스 설정의 삭제 방지가 켜져 있으면 `409 DELETE_PROTECTED`다. 실제 삭제는 몇 초 안에 GPU 서버가 한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.HOME_IN_USE, ErrorCode.DELETE_PROTECTED })
	@ApiResponse(responseCode = "202", description = "접수됨")
	@DeleteMapping("/{name}")
	public ResponseEntity<HomeResponse> delete(@AuthenticationPrincipal AuthUser me, @PathVariable String name) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(homeService.requestDelete(me.userId(), false, name));
	}
}
