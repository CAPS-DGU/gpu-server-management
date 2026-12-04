package CAPS.CAPS_GPU_Server_Manage.user.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ChangePasswordRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.MeResponse;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 계정 API */
@Tag(name = ApiTags.ME)
@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class UserController {

	private final UserService userService;

	@Operation(operationId = "getMe", summary = "내 정보 조회", description = """
			쓸 수 있는 SSH 키 수(`sshKeyCount`, 사용 기간이 끝난 키는 세지 않음)와 읽지 않은 알림 수(`unreadNotifications`)를 포함한다.""")
	@GetMapping
	public MeResponse me(@AuthenticationPrincipal AuthUser me) {
		return userService.getMe(me.userId());
	}

	@Operation(operationId = "changeMyPassword", summary = "비밀번호 변경", description = """
			현재 비밀번호를 확인한 뒤 변경한다. 변경하면 다른 기기의 로그인은 모두 끊기고, 요청을 보낸 로그인은 유지된다.
			현재 비밀번호를 틀린 횟수는 로그인 실패 횟수와 합산한다. 15분 안에 10번 틀리면 `429`를 반환한다.""")
	@ApiErrors({ ErrorCode.PASSWORD_MISMATCH, ErrorCode.TOO_MANY_REQUESTS })
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PatchMapping("/password")
	public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody ChangePasswordRequest request) {
		userService.changePassword(me.userId(), me.sessionId(), request);
		return ResponseEntity.noContent().build();
	}
}
