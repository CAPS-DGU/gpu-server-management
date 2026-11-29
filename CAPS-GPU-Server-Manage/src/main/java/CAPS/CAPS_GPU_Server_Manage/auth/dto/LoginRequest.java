package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.captcha.CaptchaService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * POST /auth/login 요청. 가입할 때 허용하는 길이(학번 20자, 비밀번호 72자)보다 긴 값은 어떤 계정과도 일치할 수 없으므로
 * DB를 조회하거나 해시를 비교하기 전에 입력 오류로 거절한다.
 */
public record LoginRequest(
		@NotBlank(message = "학번을 입력해 주세요.")
		@Size(max = 20, message = "학번은 20자까지 입력할 수 있습니다.") String studentNo,
		@NotBlank(message = "비밀번호를 입력해 주세요.")
		@Size(max = 72, message = "비밀번호는 72자까지 입력할 수 있습니다.") String password,
		CaptchaService.Solution captcha) {

	public LoginRequest(String studentNo, String password) {
		this(studentNo, password, null);
	}
}
