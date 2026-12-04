package CAPS.CAPS_GPU_Server_Manage.privilege.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.privilege.dto.PrivilegeMemberRow;
import CAPS.CAPS_GPU_Server_Manage.privilege.dto.PrivilegeRequest;
import CAPS.CAPS_GPU_Server_Manage.privilege.dto.PrivilegeResponse;
import CAPS.CAPS_GPU_Server_Manage.privilege.service.PrivilegeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 혜택(관리자): 수업, 연구과제 등으로 매주 주는 크레딧 */
@Tag(name = ApiTags.ADMIN_PRIVILEGE)
@RestController
@RequestMapping("/api/v1/admin/privileges")
@RequiredArgsConstructor
public class AdminPrivilegeController {

	private final PrivilegeService privilegeService;

	@Operation(operationId = "adminListPrivileges", summary = "혜택 목록", description = "최근에 만든 것부터.")
	@GetMapping
	public List<PrivilegeResponse> list() {
		return privilegeService.list();
	}

	@Operation(operationId = "adminCreatePrivilege", summary = "혜택 만들기", description = "사람은 명단 일괄 처리(혜택 주기)로 더한다.")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PostMapping
	public ResponseEntity<PrivilegeResponse> create(@AuthenticationPrincipal AuthUser admin, @Valid @RequestBody PrivilegeRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(privilegeService.create(admin.userId(), request));
	}

	@Operation(operationId = "adminUpdatePrivilege", summary = "혜택 수정", description = "이름, 주간 크레딧, 끝나는 날, 메모를 바꾼다.")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@PatchMapping("/{privilegeId}")
	public PrivilegeResponse update(@PathVariable Long privilegeId, @Valid @RequestBody PrivilegeRequest request) {
		return privilegeService.update(privilegeId, request);
	}

	@Operation(operationId = "adminDeletePrivilege", summary = "혜택 삭제", description = "받던 사람들의 계정과 지난 사용 기록은 그대로다.")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@DeleteMapping("/{privilegeId}")
	public ResponseEntity<Void> delete(@PathVariable Long privilegeId) {
		privilegeService.delete(privilegeId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "adminListPrivilegeMembers", summary = "혜택을 받는 사람", description = "학번순.")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@GetMapping("/{privilegeId}/members")
	public List<PrivilegeMemberRow> members(@PathVariable Long privilegeId) {
		return privilegeService.members(privilegeId);
	}

	@Operation(operationId = "adminRemovePrivilegeMember", summary = "혜택에서 빼기", description = "한 사람만 뺀다.")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@DeleteMapping("/{privilegeId}/members/{userId}")
	public ResponseEntity<Void> removeMember(@PathVariable Long privilegeId, @PathVariable Long userId) {
		privilegeService.removeMember(privilegeId, userId);
		return ResponseEntity.noContent().build();
	}
}
