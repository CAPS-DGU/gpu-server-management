package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "자동 업데이트 보고의 응답. `REQUEST`에는 시작해도 되는지(`granted`)를 담고, 그 밖에는 항상 `true`다.")
public record NodeUpdateReply(boolean granted) {
}
