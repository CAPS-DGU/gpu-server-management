package CAPS.CAPS_GPU_Server_Manage.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** POST /users/me/ssh-keys 요청. 공개 키의 형식은 SshPublicKey가 검사한다. */
public record AddSshKeyRequest(
		@NotBlank(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
		// 줄바꿈 같은 제어 문자는 허용하지 않는다
		@Pattern(regexp = "[^\\p{Cc}]*", message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		@NotBlank(message = "공개 키를 입력해 주세요.") String publicKey) {
}
