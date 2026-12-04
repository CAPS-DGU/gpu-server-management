package CAPS.CAPS_GPU_Server_Manage.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@Schema(description = """
		SSH 키의 사용 기간. `lifetimeDays`는 키를 등록한 뒤 쓸 수 있는 날수이고 0이면 기간이 없다.
		기간이 끝난 키는 접속에 쓰이지 않으며, 같은 키를 다시 등록할 수 없다.""")
public record SshKeyPolicy(
		@Min(value = 0, message = "0 이상이어야 합니다.")
		@Max(value = 365, message = "365일까지 정할 수 있습니다.") int lifetimeDays) {
}
