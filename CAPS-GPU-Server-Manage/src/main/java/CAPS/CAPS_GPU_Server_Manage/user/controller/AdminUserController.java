package CAPS.CAPS_GPU_Server_Manage.user.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AdminUserResponse;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ApproveUserRequest;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;

/** 관리자의 사용자 관리 API. 지금은 가입 승인만 있고 목록·수정·삭제는 3단계에서 더한다. */
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

	private final UserService userService;

	/** 가입 신청 승인. 본문은 없어도 된다. */
	@PostMapping("/{userId}/approve")
	public AdminUserResponse approve(@AuthenticationPrincipal AuthUser admin, @PathVariable Long userId,
			@RequestBody(required = false) ApproveUserRequest request) {
		return userService.approve(admin.userId(), userId, request);
	}
}
