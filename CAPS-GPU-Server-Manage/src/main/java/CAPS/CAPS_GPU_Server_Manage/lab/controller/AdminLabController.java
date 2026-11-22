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

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabNameRequest;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabResponse;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 연구실 관리 API */
@RestController
@RequestMapping("/api/v1/admin/labs")
@RequiredArgsConstructor
public class AdminLabController {

	private final LabService labService;

	/** 연구실 목록. 만든 순서대로 반환한다. */
	@GetMapping
	public List<LabResponse> list() {
		return labService.list();
	}

	/** 연구실 추가 */
	@ApiResponse(responseCode = "201", description = "추가됨")
	@PostMapping
	public ResponseEntity<LabResponse> create(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody LabNameRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(labService.create(admin.userId(), request));
	}

	/** 연구실 이름 수정 */
	@PatchMapping("/{labId}")
	public LabResponse rename(@AuthenticationPrincipal AuthUser admin, @PathVariable Long labId,
			@Valid @RequestBody LabNameRequest request) {
		return labService.rename(admin.userId(), labId, request);
	}
}
