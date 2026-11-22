package CAPS.CAPS_GPU_Server_Manage.image.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonProperty;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * POST /admin/images 요청. 이름 앞뒤 공백은 제거하고 저장한다.
 * libraries와 builtAt은 비워 둘 수 있고, isDefault를 보내지 않으면 false, enabled를 보내지 않으면 true로 본다.
 */
public record CreateImageRequest(
		@NotNull(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		@NotNull(message = "종류를 선택해 주세요.") ImageKind kind,
		@NotNull(message = "이미지 주소를 입력해 주세요.")
		@Size(min = 1, max = 255, message = "이미지 주소는 1~255자로 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_WHITESPACE, message = "이미지 주소에는 공백을 사용할 수 없습니다.") String reference,
		@Size(max = 2000, message = "라이브러리 목록은 2,000자까지 입력할 수 있습니다.") String libraries,
		Instant builtAt,
		@JsonProperty("isDefault") Boolean isDefault,
		Boolean enabled) {
}
