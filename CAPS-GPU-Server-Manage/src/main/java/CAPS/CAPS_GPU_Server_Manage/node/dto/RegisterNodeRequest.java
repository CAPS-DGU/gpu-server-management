package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = """
		장비 등록 요청. 이름은 50자 이하이며 앞뒤 공백은 제거하고 저장한다. `labId`는 소유 연구실이며 생략할 수 있다.""")
public record RegisterNodeRequest(
		@NotNull(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.") String name,
		Long labId) {
}
