package CAPS.CAPS_GPU_Server_Manage.setting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@Schema(description = """
		관리자 설정. `runTimeWarningMinutes`는 인스턴스가 실행 시간 제한으로 중지되기 몇 분 전에 사용자에게 알리는지다(0이면 알리지 않는다).
		실행 시간 제한은 VRAM 선택지마다 정한다(`/api/v1/admin/tiers`).""")
public record AdminSettings(
		@NotNull(message = "알림 시간을 입력해 주세요.") @Min(value = 0, message = "0 이상이어야 합니다.")
		@Max(value = 1440, message = "1440분(하루) 이하여야 합니다.") Integer runTimeWarningMinutes) {
}
