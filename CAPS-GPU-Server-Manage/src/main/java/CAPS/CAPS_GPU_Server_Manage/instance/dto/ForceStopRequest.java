package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = """
		강제 종료 요청. 사유(1~200자)는 기록으로 남고 소유자의 알림에 표시된다. 앞뒤 공백은 제거하고 저장한다.""")
public record ForceStopRequest(
		@NotNull(message = "사유를 입력해 주세요.")
		@Size(max = 200, message = "사유는 200자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "사유를 입력해 주세요.") String reason) {
}
