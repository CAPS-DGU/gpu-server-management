package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSummary;
import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		로그인 응답. `expiresIn`은 액세스 토큰의 유효 시간(초)이다.
		2단계 로그인을 켠 계정은 비밀번호가 맞아도 토큰 대신 `twoFactorChallenge`(일회용, 5분)만 받는다. 이 값과 인증 앱의 코드로
		`POST /api/v1/auth/login/2fa`를 호출하면 로그인이 끝난다. 그때 `accessToken`과 `user`는 없고 `expiresIn`은 challenge의 유효 시간이다.
		`twoFactorSetupRequired`가 `true`이면 2단계 로그인이 필수인데 아직 설정하지 않은 관리자이며, 설정하기 전에는 관리자 API를 쓸 수 없다.""")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LoginResponse(String accessToken, long expiresIn, UserSummary user, String twoFactorChallenge,
		Boolean twoFactorSetupRequired) {

	public LoginResponse(String accessToken, long expiresIn, UserSummary user) {
		this(accessToken, expiresIn, user, null, null);
	}

	public static LoginResponse challenge(String challenge, long expiresIn) {
		return new LoginResponse(null, expiresIn, null, challenge, null);
	}
}
