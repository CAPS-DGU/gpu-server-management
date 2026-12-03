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
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return adminUserService.list(new UserSearchCondition(q, role, labId, status), PageQuery.of(page, size));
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
			가입 신청을 거절하거나 필요 없는 계정을 삭제할 때 사용한다. 졸업이나 휴학처럼 잠시 떠난 사람의 계정은 삭제하지 않고 휴면으로 전환한다.
			계정과 함께 인스턴스 기록, 크레딧 내역, 알림, SSH 키, 로그인이 삭제되며 복구할 수 없다. 홈은 삭제가 요청되어 Runner가 스토리지에서 지운다.
			이 계정이 다른 사용자에게 지급한 크레딧은 받은 사용자의 내역에 남고, 지급한 사람만 비워진다.
			실행 중이거나 종료 중인 인스턴스가 있으면 삭제할 수 없다(`409 USER_IN_USE`). 인스턴스를 먼저 종료한다.
			같은 학번으로 계정을 다시 만들어도 이전 홈이 지워지기 전에는 같은 이름의 홈을 만들 수 없다(`409 HOME_BEING_DELETED`).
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
