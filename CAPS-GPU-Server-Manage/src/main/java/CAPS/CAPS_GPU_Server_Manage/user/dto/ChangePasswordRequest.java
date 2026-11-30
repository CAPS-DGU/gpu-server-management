package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.PasswordPolicy;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = """
		비밀번호 변경 요청. 새 비밀번호는 8~72자이며 영문과 숫자를 모두 포함해야 하고, 공백과 한글은 사용할 수 없다.
		`consent`는 개인정보 수집·이용 동의다. 아직 동의하지 않은 계정(관리자가 명단으로 만든 계정, 내 정보의 `consentNeeded`)은 `true`로 보내야 한다.""")
public record ChangePasswordRequest(
		@NotBlank(message = "현재 비밀번호를 입력해 주세요.")
		@Size(max = 72, message = "비밀번호는 72자까지 입력할 수 있습니다.") String currentPassword,
		@NotNull(message = "새 비밀번호를 입력해 주세요.")
		@Pattern(regexp = PasswordPolicy.REGEX, message = PasswordPolicy.MESSAGE) String newPassword,
		Boolean consent) {

	public ChangePasswordRequest(String currentPassword, String newPassword) {
		this(currentPassword, newPassword, null);
	}
}
