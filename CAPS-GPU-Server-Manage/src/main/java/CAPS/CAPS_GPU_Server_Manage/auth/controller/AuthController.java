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
import CAPS.CAPS_GPU_Server_Manage.twofactor.dto.TwoFactorDtos;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.RefreshResult;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupRequest;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.TokenResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.service.AuthService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 인증 API. 모두 액세스 토큰 없이 호출할 수 있다. */
@Tag(name = ApiTags.AUTH)
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

	private final AuthService authService;
	private final RefreshCookie refreshCookie;

	@Operation(operationId = "signup", summary = "가입 신청", description = """
			승인 대기(`PENDING`) 상태의 계정을 만든다. 관리자가 승인해야 로그인할 수 있다.
			같은 IP에서 한 시간에 10번 넘게 신청하면 `429`를 반환한다.""")
	@ApiErrors({ ErrorCode.STUDENT_NO_DUPLICATED, ErrorCode.TOO_MANY_REQUESTS })
	@ApiResponse(responseCode = "201", description = "승인 대기 계정이 생성됨")
	@PostMapping("/signup")
	public ResponseEntity<SignupResponse> signup(@Valid @RequestBody SignupRequest request,
			HttpServletRequest httpRequest) {
		SignupResponse body = authService.signup(request, httpRequest.getRemoteAddr());
		return ResponseEntity.status(HttpStatus.CREATED).body(body);
	}

	@Operation(operationId = "login", summary = "로그인", description = """
			액세스 토큰은 응답 본문으로, 리프레시 토큰은 `refresh_token` 쿠키(HttpOnly)로 전달한다.
			응답의 `user.mustChangePassword`가 `true`이면 비밀번호를 변경하기 전에는 내 정보 조회와 비밀번호 변경만 호출할 수 있다.

			- 학번이 없거나 비밀번호가 틀리면 `401 INVALID_CREDENTIALS`를 반환한다. 승인 대기와 비활성 상태는 비밀번호가 맞을 때만 알려 준다.
			- 같은 계정으로 15분 안에 비밀번호를 10번 틀리면 최대 15분 동안 `429`를 반환한다. 그동안에는 올바른 비밀번호도 거절한다.""")
	@ApiErrors({ ErrorCode.INVALID_CREDENTIALS, ErrorCode.ACCOUNT_PENDING, ErrorCode.ACCOUNT_DISABLED,
			ErrorCode.TOO_MANY_REQUESTS })
	@PostMapping("/login")
	public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
			HttpServletRequest httpRequest) {
		return withCookie(authService.login(request, httpRequest.getRemoteAddr()));
	}

	@Operation(operationId = "loginSecondStep", summary = "로그인 2단계", description = """
			2단계 로그인을 켠 계정의 로그인을 끝낸다. 로그인 응답의 `twoFactorChallenge`와 인증 앱의 6자리 코드(또는 복구 코드)를 보낸다.
			응답은 로그인과 같다. 코드가 틀리면 `400 TWO_FACTOR_CODE_INVALID`, challenge가 없거나 만료됐거나 5번 틀렸으면
			`400 TWO_FACTOR_CHALLENGE_EXPIRED`(처음부터 다시 로그인).""")
	@ApiErrors({ ErrorCode.TWO_FACTOR_CODE_INVALID, ErrorCode.TWO_FACTOR_CHALLENGE_EXPIRED, ErrorCode.ACCOUNT_DISABLED })
	@PostMapping("/login/2fa")
	public ResponseEntity<LoginResponse> loginSecondStep(@Valid @RequestBody TwoFactorDtos.SecondStep request) {
		return withCookie(authService.loginSecondStep(request.challenge(), request.code()));
	}

	/** 토큰을 발급한 로그인에만 리프레시 쿠키를 붙인다(2단계 로그인의 첫 단계에는 없다) */
	private ResponseEntity<LoginResponse> withCookie(LoginResult result) {
		if (result.refreshToken() == null) {
			return ResponseEntity.ok(result.body());
		}
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, refreshCookie.issue(result.refreshToken()).toString())
				.body(result.body());
	}

	@Operation(operationId = "refreshToken", summary = "액세스 토큰 재발급", description = """
			`refresh_token` 쿠키로 새 액세스 토큰을 발급한다. 본문과 `Authorization` 헤더는 필요 없다.
			쿠키도 새 값으로 바뀌며, 한 번 사용한 리프레시 토큰은 다시 사용할 수 없다.
			쿠키가 없거나, 만료됐거나, 로그아웃한 로그인의 쿠키이면 `401 TOKEN_INVALID`를 반환한다. 이때는 다시 로그인해야 한다.""")
	@ApiErrors({ ErrorCode.TOKEN_INVALID })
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

	@Operation(operationId = "logout", summary = "로그아웃", description = """
			`refresh_token` 쿠키가 속한 로그인을 끊고 쿠키를 삭제한다. 그 로그인에서 발급한 액세스 토큰도 바로 사용할 수 없게 된다.
			액세스 토큰이 만료된 뒤에도 호출할 수 있다. 쿠키가 없거나 이미 로그아웃한 상태여도 `204`를 반환한다.""")
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/logout")
	public ResponseEntity<Void> logout(@CookieValue(name = RefreshCookie.NAME, required = false) String refreshToken) {
		authService.logout(refreshToken);
		return ResponseEntity.noContent()
				.header(HttpHeaders.SET_COOKIE, refreshCookie.clear().toString())
				.build();
	}
}
