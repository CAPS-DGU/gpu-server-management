package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		VRAM 선택지의 지금 상태. `AVAILABLE`은 지금 만들 수 있음, `FULL`은 이 선택지를 받는 서버가 있지만 지금 자리가 없음,
		`MAINTENANCE`는 이 선택지를 받는 서버가 모두 업데이트 중이거나 점검 모드이거나 보고가 끊겨 지금 받지 못함,
		`UNAVAILABLE`은 이 선택지를 받는 서버가 없거나 티어를 제공하지 않음이다.""")
public enum OptionState {
	AVAILABLE,
	FULL,
	MAINTENANCE,
	UNAVAILABLE
}
