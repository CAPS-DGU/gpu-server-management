package CAPS.CAPS_GPU_Server_Manage.twofactor.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.twofactor.dto.TwoFactorDtos;
import CAPS.CAPS_GPU_Server_Manage.twofactor.service.TwoFactorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 2단계 로그인(인증 앱, TOTP)과 관리자의 초기화 */
@Tag(name = ApiTags.ME)
@RestController
@RequiredArgsConstructor
public class TwoFactorController {

	private final TwoFactorService twoFactorService;

	@Operation(operationId = "getTwoFactor", summary = "내 2단계 로그인 상태")
	@GetMapping("/api/v1/users/me/2fa")
	public TwoFactorDtos.Status status(@AuthenticationPrincipal AuthUser me) {
		return twoFactorService.status(me.userId());
	}

	@Operation(operationId = "setupTwoFactor", summary = "2단계 로그인 설정 시작", description = """
			인증 앱에 넣을 비밀 값과 QR 코드용 주소를 반환한다. 10분 안에 인증 앱의 코드로 `enable`을 호출하면 켜진다.""")
	@ApiErrors({ ErrorCode.TWO_FACTOR_STATE })
	@PostMapping("/api/v1/users/me/2fa/setup")
	public TwoFactorDtos.Setup setup(@AuthenticationPrincipal AuthUser me) {
		return twoFactorService.setup(me.userId());
	}

	@Operation(operationId = "enableTwoFactor", summary = "2단계 로그인 켜기", description = """
			설정 시작에서 받은 비밀 값으로 인증 앱이 만든 6자리 코드를 확인하고 켠다. 복구 코드 10개를 이번 한 번만 반환한다.""")
	@ApiErrors({ ErrorCode.TWO_FACTOR_CODE_INVALID, ErrorCode.TWO_FACTOR_STATE })
	@PostMapping("/api/v1/users/me/2fa/enable")
	public TwoFactorDtos.RecoveryCodes enable(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody TwoFactorDtos.Code request) {
		return twoFactorService.enable(me.userId(), request.code());
	}

	@Operation(operationId = "disableTwoFactor", summary = "2단계 로그인 끄기", description = """
			현재 비밀번호로 확인한다. 2단계 로그인이 필수인 계정(설정이 켜진 서버의 관리자)은 끌 수 없다(`409 TWO_FACTOR_REQUIRED`).""")
	@ApiErrors({ ErrorCode.PASSWORD_MISMATCH, ErrorCode.TWO_FACTOR_REQUIRED, ErrorCode.TWO_FACTOR_STATE })
	@PostMapping("/api/v1/users/me/2fa/disable")
	public ResponseEntity<Void> disable(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody TwoFactorDtos.Password request) {
		twoFactorService.disable(me.userId(), request.password());
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "regenerateRecoveryCodes", summary = "복구 코드 다시 만들기", description = """
			현재 비밀번호로 확인하고, 쓰지 않은 복구 코드를 모두 지운 뒤 새 복구 코드 10개를 반환한다.""")
	@ApiErrors({ ErrorCode.PASSWORD_MISMATCH, ErrorCode.TWO_FACTOR_STATE })
	@PostMapping("/api/v1/users/me/2fa/recovery-codes")
	public TwoFactorDtos.RecoveryCodes regenerate(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody TwoFactorDtos.Password request) {
		return twoFactorService.regenerateRecoveryCodes(me.userId(), request.password());
	}

	@Operation(operationId = "resetUserTwoFactor", summary = "사용자의 2단계 로그인 초기화(관리자)", description = """
			인증 앱과 복구 코드를 모두 잃은 사용자를 위해 2단계 로그인을 끈다. 본인 확인은 관리자가 따로 한다.""")
	@Tag(name = ApiTags.ADMIN_USER)
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PostMapping("/api/v1/admin/users/{userId}/2fa/reset")
	public ResponseEntity<Void> reset(@AuthenticationPrincipal AuthUser me, @PathVariable Long userId) {
		twoFactorService.reset(me.userId(), userId);
		return ResponseEntity.noContent().build();
	}
}
