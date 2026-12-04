package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** null은 "보내지 않음"이다. 메모는 빈 문자열을, 자동 중지는 0을 보내 없앤다. */
@Schema(description = """
		인스턴스 설정 수정. 본문에 넣은 필드만 바꾼다. 실행 중에도 바꿀 수 있다.
		`memo`는 200자 이하이며 빈 문자열을 보내면 지운다. `autoStopHours`는 1~720이며 0을 보내면 끈다.
		선택지에 실행 시간 제한이 있으면 그 값 이하여야 하고, 실행 중이면 이미 실행한 시간보다 길어야 한다.""")
public record UpdateInstanceSettingsRequest(
		@Size(max = 200, message = "메모는 200자 이하여야 합니다.") String memo,
		Boolean deleteProtected,
		@Min(value = 0, message = "자동 중지 시간은 0 이상이어야 합니다.")
		@Max(value = 720, message = "자동 중지 시간은 720시간(30일) 이하여야 합니다.") Integer autoStopHours) {
}
