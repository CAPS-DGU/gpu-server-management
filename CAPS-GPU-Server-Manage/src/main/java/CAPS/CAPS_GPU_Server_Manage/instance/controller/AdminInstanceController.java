package CAPS.CAPS_GPU_Server_Manage.instance.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.AdminInstanceRow;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.ForceStopRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceQueryService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 인스턴스 API */
@Tag(name = ApiTags.ADMIN_INSTANCE)
@RestController
@RequestMapping("/api/v1/admin/instances")
@RequiredArgsConstructor
public class AdminInstanceController {

	private final InstanceService instanceService;
	private final InstanceQueryService instanceQueryService;

	@Operation(operationId = "adminListInstances", summary = "전체 인스턴스 목록 조회", description = """
			최신순으로 정렬한다. 지정하지 않은 조건은 적용하지 않는다.""")
	@GetMapping
	public PageResponse<AdminInstanceRow> list(
			@RequestParam(required = false) Long userId,
			@RequestParam(required = false) Long tierId,
			@Parameter(description = "인스턴스가 배치된 장비의 id. 지정하면 배치 전인 인스턴스는 포함되지 않는다") @RequestParam(required = false) Long nodeId,
			@Parameter(description = "상태. 여러 개 지정할 수 있고, 생략하면 끝난 인스턴스까지 모두 포함한다") @RequestParam(required = false) List<InstanceStatus> status,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return instanceQueryService.search(new InstanceSearchCondition(userId, tierId, nodeId, status),
				PageQuery.of(page, size));
	}

	@Operation(operationId = "adminForceStopInstance", summary = "인스턴스 강제 종료", description = """
			사유를 기록하고 종료 중(`STOPPING`) 상태로 바꾼다. 소유자에게 알림이 생성된다.
			이미 종료 중이거나 끝난 인스턴스는 강제 종료할 수 없다(`409 INVALID_INSTANCE_STATE`).""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_INSTANCE_STATE })
	@ApiResponse(responseCode = "202", description = "접수됨")
	@PostMapping("/{instanceId}/force-stop")
	public ResponseEntity<AdminInstanceRow> forceStop(@AuthenticationPrincipal AuthUser admin,
			@PathVariable Long instanceId, @Valid @RequestBody ForceStopRequest request) {
		return ResponseEntity.status(HttpStatus.ACCEPTED)
				.body(instanceService.forceStop(admin.userId(), instanceId, request));
	}
}
