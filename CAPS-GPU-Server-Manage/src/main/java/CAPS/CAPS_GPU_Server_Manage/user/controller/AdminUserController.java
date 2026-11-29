package CAPS.CAPS_GPU_Server_Manage.user.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AdminUserResponse;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ApproveUserRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ResetPasswordResponse;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UpdateUserRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.user.service.AdminUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 사용자 관리 API */
@Tag(name = ApiTags.ADMIN_USER)
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

	private final AdminUserService adminUserService;

	@Operation(operationId = "adminListUsers", summary = "사용자 목록 조회", description = """
			승인 대기 계정이 맨 위에 나온다. 지정하지 않은 조건은 적용하지 않는다.""")
	@GetMapping
	public PageResponse<AdminUserResponse> list(
			@Parameter(description = "학번이나 이름에 포함된 문자열") @RequestParam(required = false) String q,
			@RequestParam(required = false) Role role,
			@Parameter(description = "소속 연구실 id") @RequestParam(required = false) Long labId,
			@RequestParam(required = false) UserStatus status,
			@Parameter(description = "이용 기한이 이날 이전(포함)인 계정만. 예: 오늘부터 14일 뒤를 주면 곧 끝나거나 이미 끝난 계정")
			@RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate accessEndsBy,
			@Parameter(description = "이용 기한이 이날 이후(포함)인 계정만. accessEndsBy와 함께 주면 그 사이에 끝나는 계정")
			@RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate accessEndsFrom,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return adminUserService.list(new UserSearchCondition(q, role, labId, status, accessEndsBy, accessEndsFrom), PageQuery.of(page, size));
	}

	@Operation(operationId = "adminApproveUser", summary = "가입 승인", description = """
			승인 대기 계정을 활성(`ACTIVE`) 상태로 바꾼다.
			본문에 `role`, `labId`를 넣으면 승인과 동시에 역할과 소속을 지정한다. 본문은 생략할 수 있다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.USER_NOT_PENDING })
	@PostMapping("/{userId}/approve")
	public AdminUserResponse approve(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId,
			@RequestBody(required = false) ApproveUserRequest request) {
		return adminUserService.approve(admin.userId(), userId, request);
	}

	@Operation(operationId = "adminUpdateUser", summary = "사용자 수정", description = """
			역할, 소속, 이름, 상태 중 본문에 넣은 필드만 변경한다.

			- `labId`를 `null`로 보내면 소속이 해제된다.
			- `status`는 `ACTIVE` 또는 `DISABLED`만 지정할 수 있다. `DISABLED`로 변경하면 그 계정의 로그인이 모두 끊긴다.
			- 승인 대기 계정의 `status`는 이 API로 변경할 수 없다. 가입 승인 API나 사용자 삭제 API를 사용한다.
			- 역할을 변경하면 이미 발급된 토큰에도 바로 적용된다.
			- 자기 계정의 역할과 상태는 다른 값으로 변경할 수 없다(`403 FORBIDDEN`).""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PatchMapping("/{userId}")
	public AdminUserResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId,
			@Valid @RequestBody UpdateUserRequest request) {
		return adminUserService.update(admin.userId(), userId, request);
	}

	@Operation(operationId = "adminDeleteUser", summary = "사용자 삭제", description = """
			가입 신청을 거절하거나 잘못 만든 계정을 삭제할 때 사용한다.
			인스턴스 이력이나 크레딧 내역이 있는 계정, 크레딧을 부여하거나 조정한 적이 있는 관리자 계정은 삭제할 수 없다(`409 USER_IN_USE`). 이런 계정은 비활성화한다.
			자기 계정은 삭제할 수 없다(`403 FORBIDDEN`).""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.USER_IN_USE })
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@DeleteMapping("/{userId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId) {
		adminUserService.delete(admin.userId(), userId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "adminResetUserPassword", summary = "비밀번호 초기화", description = """
			임시 비밀번호를 발급한다. 임시 비밀번호는 이 응답에서만 확인할 수 있다.
			그 계정의 로그인이 모두 끊기며, 다음에 로그인하면 비밀번호를 먼저 변경해야 한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PostMapping("/{userId}/reset-password")
	public ResetPasswordResponse resetPassword(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId) {
		return adminUserService.resetPassword(admin.userId(), userId);
	}
}
