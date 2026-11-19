package CAPS.CAPS_GPU_Server_Manage.user.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ChangePasswordRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.MeResponse;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 계정 API */
@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class UserController {

	private final UserService userService;

	/** 내 정보 */
	@GetMapping
	public MeResponse me(@AuthenticationPrincipal AuthUser me) {
		return userService.getMe(me.userId());
	}

	/** 비밀번호 변경 */
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PatchMapping("/password")
	public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody ChangePasswordRequest request) {
		userService.changePassword(me.userId(), me.sessionId(), request);
		return ResponseEntity.noContent().build();
	}
}
