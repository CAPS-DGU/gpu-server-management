package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** POST /admin/labs, PATCH /admin/labs/{labId} 요청. 이름 앞뒤의 공백은 떼고 저장한다. */
public record LabNameRequest(
		@NotNull(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 쓸 수 없는 문자가 들어 있습니다.") String name) {
}
