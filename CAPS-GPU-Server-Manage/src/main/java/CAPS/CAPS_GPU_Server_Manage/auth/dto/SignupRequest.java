package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.user.domain.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** POST /auth/signup 요청 */
public record SignupRequest(
		@NotNull(message = "학번을 입력해 주세요.")
		@Pattern(regexp = "^[a-z0-9]{4,20}$", message = "영소문자와 숫자 4~20자여야 합니다.") String studentNo,
		@NotBlank(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.PERSON_NAME, message = TextRules.PERSON_NAME_MESSAGE) String name,
		@NotNull(message = "비밀번호를 입력해 주세요.")
		@Pattern(regexp = PasswordPolicy.REGEX, message = PasswordPolicy.MESSAGE) String password) {
}
