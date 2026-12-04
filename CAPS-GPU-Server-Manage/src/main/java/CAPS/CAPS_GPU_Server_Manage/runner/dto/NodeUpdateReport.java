package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = """
		장비 자동 업데이트의 보고. `REQUEST`는 업데이트를 시작해도 되는지 묻는다(활성 인스턴스가 없을 때만 허락).
		`FINISHED`는 업데이트와 점검을 마쳤음을, `FAILED`는 점검에 실패했음을 알린다. `ABORTED`는 아무것도 바꾸지 못하고
		그만뒀음을 알린다(내려받기 실패, SHA-256 불일치 등). 장비는 바로 다시 인스턴스를 받고 Runner가 나중에 다시 시도한다. `message`는 사유,
		`runnerVersion`은 보고하는 Runner의 버전이다.""")
public record NodeUpdateReport(
		@NotNull(message = "phase를 보내 주세요.") Phase phase,
		@Size(max = 300, message = "message는 300자까지 보낼 수 있습니다.") String message,
		@Size(max = 40, message = "runnerVersion은 40자까지 보낼 수 있습니다.") String runnerVersion) {

	public enum Phase {
		REQUEST,
		FINISHED,
		FAILED,
		ABORTED
	}
}
