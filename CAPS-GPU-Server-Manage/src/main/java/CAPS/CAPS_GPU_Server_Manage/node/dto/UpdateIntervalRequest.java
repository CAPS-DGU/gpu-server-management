package CAPS.CAPS_GPU_Server_Manage.node.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record UpdateIntervalRequest(
		@NotNull(message = "간격을 입력해 주세요.") @Min(value = 0, message = "0 이상이어야 합니다.")
		@Max(value = 720, message = "720시간(30일) 이하여야 합니다.") Integer intervalHours) {
}
