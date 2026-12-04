package CAPS.CAPS_GPU_Server_Manage.node.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.node.dto.ApproveReleaseRequest;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeUpdateSettings;
import CAPS.CAPS_GPU_Server_Manage.node.dto.RunnerRelease;
import CAPS.CAPS_GPU_Server_Manage.node.dto.UpdateIntervalRequest;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeUpdateService;
import CAPS.CAPS_GPU_Server_Manage.node.service.RunnerReleaseCatalog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "관리자: 장비 자동 업데이트")
@RestController
@RequestMapping("/api/v1/admin/node-updates")
@RequiredArgsConstructor
public class AdminNodeUpdateController {

	private final NodeUpdateService nodeUpdateService;
	private final RunnerReleaseCatalog releaseCatalog;

	@Operation(operationId = "adminGetNodeUpdateSettings", summary = "자동 업데이트 설정 조회")
	@GetMapping
	public NodeUpdateSettings get() {
		return nodeUpdateService.get();
	}

	@Operation(operationId = "adminListRunnerReleases", summary = "승인할 수 있는 릴리스 목록", description = """
			이 저장소의 최근 릴리스를 GitHub에서 읽어 새것부터 돌려준다(5분 동안 기억한다). 승인할 때는 여기서 받은
			`version`, `bundleUrl`, `sha256`을 그대로 보낸다.""")
	@ApiErrors({ ErrorCode.RELEASE_LIST_UNAVAILABLE })
	@GetMapping("/releases")
	public List<RunnerRelease> releases() {
		return releaseCatalog.list();
	}

	@Operation(operationId = "adminPutNodeUpdateInterval", summary = "자동 업데이트 간격 변경", description = """
			장비가 비어 있고 마지막 업데이트 뒤 이 시간이 지나면 Runner가 업데이트를 시작한다. 0이면 끈다.""")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PutMapping("/interval")
	public NodeUpdateSettings putInterval(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody UpdateIntervalRequest request) {
		return nodeUpdateService.putInterval(admin.userId(), request.intervalHours());
	}

	@Operation(operationId = "adminApproveRunnerRelease", summary = "Runner 릴리스 승인", description = """
			장비가 다음 업데이트 때 이 릴리스의 Runner로 바뀐다. 주소는 이 저장소 릴리스의 설치 묶음이어야 하고,
			Runner는 내려받은 파일의 SHA-256이 여기 적은 값과 같을 때만 설치한다.""")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PostMapping("/approved")
	public NodeUpdateSettings approve(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody ApproveReleaseRequest request) {
		return nodeUpdateService.approve(admin.userId(), request);
	}

	@Operation(operationId = "adminRevokeRunnerRelease", summary = "Runner 릴리스 승인 취소")
	@DeleteMapping("/approved")
	public NodeUpdateSettings revoke(@AuthenticationPrincipal AuthUser admin) {
		return nodeUpdateService.revoke(admin.userId());
	}
}
