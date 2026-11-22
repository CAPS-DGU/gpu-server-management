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
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 사용자 관리 API */
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

	private final AdminUserService adminUserService;

	/** 사용자 목록. q는 학번이나 이름에 포함된 문자열이고, 나머지 조건은 비우면 적용하지 않는다. */
	@GetMapping
	public PageResponse<AdminUserResponse> list(
			@RequestParam(required = false) String q,
			@RequestParam(required = false) Role role,
			@RequestParam(required = false) Long labId,
			@RequestParam(required = false) UserStatus status,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return adminUserService.list(new UserSearchCondition(q, role, labId, status), PageQuery.of(page, size));
	}

	/** 가입 신청 승인. 본문은 없어도 된다. */
	@PostMapping("/{userId}/approve")
	public AdminUserResponse approve(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId,
			@RequestBody(required = false) ApproveUserRequest request) {
		return adminUserService.approve(admin.userId(), userId, request);
	}

	/** 역할, 소속, 이름, 상태(비활성화, 다시 활성화) 변경. 보낸 필드만 바뀐다. */
	@PatchMapping("/{userId}")
	public AdminUserResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId,
			@Valid @RequestBody UpdateUserRequest request) {
		return adminUserService.update(admin.userId(), userId, request);
	}

	/** 가입 신청 거절, 잘못 만든 계정 삭제 */
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@DeleteMapping("/{userId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId) {
		adminUserService.delete(admin.userId(), userId);
		return ResponseEntity.noContent().build();
	}

	/** 비밀번호 초기화. 임시 비밀번호는 이 응답에서만 볼 수 있다. */
	@PostMapping("/{userId}/reset-password")
	public ResetPasswordResponse resetPassword(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId) {
		return adminUserService.resetPassword(admin.userId(), userId);
	}
}
