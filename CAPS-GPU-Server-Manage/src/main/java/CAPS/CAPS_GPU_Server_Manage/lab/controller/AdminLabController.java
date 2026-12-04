package CAPS.CAPS_GPU_Server_Manage.lab.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabNameRequest;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabResponse;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 연구실 관리 API */
@Tag(name = ApiTags.ADMIN_LAB)
@RestController
@RequestMapping("/api/v1/admin/labs")
@RequiredArgsConstructor
public class AdminLabController {

	private final LabService labService;

	@Operation(operationId = "adminListLabs", summary = "연구실 목록 조회", description = """
			만든 순서대로 반환한다. 구성원 수, 구성원의 크레딧 합계, 연구실의 주 크레딧과 이번 주에 쓴 양, 책임자를 포함한다.""")
	@GetMapping
	public List<LabResponse> list() {
		return labService.list();
	}

	@Operation(operationId = "adminCreateLab", summary = "연구실 추가")
	@ApiErrors({ ErrorCode.LAB_NAME_DUPLICATED })
	@ApiResponse(responseCode = "201", description = "추가됨")
	@PostMapping
	public ResponseEntity<LabResponse> create(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody LabNameRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(labService.create(admin.userId(), request));
	}

	@Operation(operationId = "adminRenameLab", summary = "연구실 이름 수정")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.LAB_NAME_DUPLICATED })
	@PatchMapping("/{labId}")
	public LabResponse rename(@AuthenticationPrincipal AuthUser admin, @PathVariable Long labId,
			@Valid @RequestBody LabNameRequest request) {
		return labService.rename(admin.userId(), labId, request);
	}

	@Operation(operationId = "adminSetLabCredits", summary = "연구실의 주 크레딧 설정", description = """
			구성원이 함께 쓰는 주 크레딧을 정한다. 매주 월요일 0시(서울)에 다시 채워지고 이월하지 않는다. 0이면 연구실 크레딧을 쓰지 않는다.
			바로 적용되고, 이번 주에 이미 쓴 양은 그대로 센다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PatchMapping("/{labId}/credits")
	public LabResponse changeCredits(@AuthenticationPrincipal AuthUser admin, @PathVariable Long labId,
			@Valid @RequestBody CAPS.CAPS_GPU_Server_Manage.lab.dto.LabCreditsRequest request) {
		return labService.changeCredits(admin.userId(), labId, request);
	}
}
