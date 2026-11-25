package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 공개 키의 형식은 SshPublicKey가 검사한다. */
@Schema(description = """
		SSH 키 등록 요청. `name`은 키를 구분하는 이름(50자 이하), `publicKey`는 공개 키(`.pub` 파일)의 한 줄이다.""")
public record AddSshKeyRequest(
		@NotNull(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		@NotBlank(message = "공개 키를 입력해 주세요.") String publicKey) {
}
