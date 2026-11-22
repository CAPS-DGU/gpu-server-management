package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** PATCH /users/me/password 요청 */
public record ChangePasswordRequest(
		@NotBlank(message = "현재 비밀번호를 입력해 주세요.")
		@Size(max = 72, message = "비밀번호는 72자까지 입력할 수 있습니다.") String currentPassword,
		@NotNull(message = "새 비밀번호를 입력해 주세요.")
		@Pattern(regexp = PasswordPolicy.REGEX, message = PasswordPolicy.MESSAGE) String newPassword) {
}
