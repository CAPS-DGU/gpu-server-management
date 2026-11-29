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

/** 관리자의 홈 API */
@Tag(name = ApiTags.ADMIN_STORAGE)
@RestController
@RequestMapping("/api/v1/admin/homes")
@RequiredArgsConstructor
public class AdminHomeController {

	private final HomeService homeService;

	@Operation(operationId = "adminListHomes", summary = "홈 목록", description = """
			모든 사용자의 홈과 소유자. 최근에 쓴 것부터 정렬한다.""")
	@GetMapping
	public List<HomeResponse> list() {
		return homeService.listAll();
	}

	@Operation(operationId = "adminDeleteHome", summary = "홈 삭제", description = """
			홈의 파일을 모두 지우도록 요청한다. 이 홈을 쓰는 인스턴스가 실행 중이면 `409 HOME_IN_USE`다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.HOME_IN_USE })
	@ApiResponse(responseCode = "202", description = "접수됨")
	@DeleteMapping("/{name}")
	public ResponseEntity<HomeResponse> delete(@AuthenticationPrincipal AuthUser admin, @PathVariable String name) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(homeService.requestDelete(admin.userId(), true, name));
	}
}
