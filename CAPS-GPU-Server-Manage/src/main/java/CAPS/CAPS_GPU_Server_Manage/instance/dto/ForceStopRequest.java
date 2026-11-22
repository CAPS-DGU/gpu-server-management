package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** POST /admin/instances/{instanceId}/force-stop 요청. 사유는 기록으로 남고 소유자에게 보인다. 앞뒤의 공백은 제거하고 저장한다. */
public record ForceStopRequest(
		@NotNull(message = "사유를 입력해 주세요.")
		@Size(max = 200, message = "사유는 200자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "사유를 입력해 주세요.") String reason) {
}
