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

import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.AdminInstanceRow;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.ForceStopRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceQueryService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 인스턴스 API */
@RestController
@RequestMapping("/api/v1/admin/instances")
@RequiredArgsConstructor
public class AdminInstanceController {

	private final InstanceService instanceService;
	private final InstanceQueryService instanceQueryService;

	/** 인스턴스 목록. 비운 조건은 적용하지 않고, status는 여러 개를 지정할 수 있다. 지정하지 않으면 종료된 인스턴스까지 모두 포함한다. */
	@GetMapping
	public PageResponse<AdminInstanceRow> list(
			@RequestParam(required = false) Long userId,
			@RequestParam(required = false) Long tierId,
			@RequestParam(required = false) Long nodeId,
			@RequestParam(required = false) List<InstanceStatus> status,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return instanceQueryService.search(new InstanceSearchCondition(userId, tierId, nodeId, status),
				PageQuery.of(page, size));
	}

	/** 강제 종료 접수. 사유를 기록하고 종료 중(STOPPING)으로 바꾼다. */
	@ApiResponse(responseCode = "202", description = "접수됨")
	@PostMapping("/{instanceId}/force-stop")
	public ResponseEntity<AdminInstanceRow> forceStop(@AuthenticationPrincipal AuthUser admin,
			@PathVariable Long instanceId, @Valid @RequestBody ForceStopRequest request) {
		return ResponseEntity.status(HttpStatus.ACCEPTED)
				.body(instanceService.forceStop(admin.userId(), instanceId, request));
	}
}
