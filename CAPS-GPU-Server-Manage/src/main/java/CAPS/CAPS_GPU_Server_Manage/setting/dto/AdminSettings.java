package CAPS.CAPS_GPU_Server_Manage.setting.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@Schema(description = """
		관리자 설정. `runTimeLimitHours`는 카드를 나눠 쓰는 사양의 인스턴스가 저절로 중지되기까지의 실행 시간(0이면 끔)이고,
		`runTimeWarningMinutes`는 그보다 몇 분 전에 사용자에게 알리는지다. 카드 한 장을 다 쓰는 사양에는 상한이 없다.
		실행 시간에는 서버의 보고가 끊겨 과금하지 않은 시간을 넣지 않는다.""")
public record AdminSettings(
		@NotNull(message = "실행 시간 상한을 입력해 주세요.") @Min(value = 0, message = "0 이상이어야 합니다.")
		@Max(value = 720, message = "720시간(30일) 이하여야 합니다.") Integer runTimeLimitHours,
		@NotNull(message = "알림 시간을 입력해 주세요.") @Min(value = 0, message = "0 이상이어야 합니다.")
		@Max(value = 1440, message = "1440분(하루) 이하여야 합니다.") Integer runTimeWarningMinutes) {
}
