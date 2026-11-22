package CAPS.CAPS_GPU_Server_Manage.auth.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginRequest;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginResult;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.RefreshResult;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupRequest;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.TokenResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.service.AuthService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 인증 API. 모두 로그인 없이 호출할 수 있다. */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

	private final AuthService authService;
	private final RefreshCookie refreshCookie;

	/** 가입 신청 */
	@ApiResponse(responseCode = "201", description = "승인 대기 계정이 생성됨")
	@PostMapping("/signup")
	public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request,
			HttpServletRequest httpRequest) {
		SignupResponse body = authService.signup(request, httpRequest.getRemoteAddr());
		return ResponseEntity.status(HttpStatus.CREATED).body(body);
	}

	/** 로그인. 리프레시 토큰은 쿠키로 전달한다. */
	@PostMapping("/login")
	public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
			HttpServletRequest httpRequest) {
		LoginResult result = authService.login(request, httpRequest.getRemoteAddr());
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, refreshCookie.issue(result.refreshToken()).toString())
				.body(result.body());
	}

	/** 액세스 토큰 재발급. 리프레시 토큰도 새 값으로 바뀐다. */
	@PostMapping("/refresh")
	public ResponseEntity<TokenResponse> refresh(
			@CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
		if (refreshToken == null) {
			throw new ApiException(ErrorCode.TOKEN_INVALID);
		}
		RefreshResult result = authService.refresh(refreshToken);
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, refreshCookie.issue(result.refreshToken()).toString())
				.body(result.body());
	}

	/** 로그아웃. 액세스 토큰이 만료된 뒤에도 로그아웃할 수 있도록 쿠키만 확인한다. */
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/logout")
	public ResponseEntity<Void> logout(@CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
		authService.logout(refreshToken);
		return ResponseEntity.noContent()
				.header(HttpHeaders.SET_COOKIE, refreshCookie.clear().toString())
				.build();
	}
}
