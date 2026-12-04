package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierKind;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@Schema(description = """
		VRAM 선택지 추가. 이름("Entry 6 GB")과 요율(티어 요율 × VRAM × 카드 수)은 티어에서 정한다.
		`kind`가 `SLICE`이면 카드를 나눠 쓰며 가용 크기가 `vramGib` GiB이고 `cardCount`는 1이다. `WHOLE`이면 카드에 적힌 메모리가 `vramGib` GB 이상인 카드를 `cardCount`장 쓴다.
		`runTimeLimitHours`는 실행 시간 제한(시간)이며 0이면 제한이 없다.
		생략하면 `cardCount`는 1, `computeMode`는 `UNLIMITED`, `practice`는 `false`, `enabled`는 `true`,
		`runTimeLimitHours`는 `SLICE`이면 4, `WHOLE`이면 제한 없음이다.""")
public record CreateTierRequest(
		@NotNull(message = "티어를 골라 주세요.") Long gradeId,
		@NotNull(message = "종류를 골라 주세요.") TierKind kind,
		@NotNull(message = "VRAM을 입력해 주세요.")
		@Min(value = 1, message = "VRAM은 1GB 이상이어야 합니다.")
		@Max(value = 1024, message = "VRAM은 1024GB 이하여야 합니다.") Integer vramGib,
		@Min(value = 1, message = "카드 수는 1 이상이어야 합니다.")
		@Max(value = 8, message = "카드 수는 8 이하여야 합니다.") Integer cardCount,
		@NotNull(message = "디스크 할당량을 입력해 주세요.")
		@Min(value = 1, message = "디스크 할당량은 1GB 이상이어야 합니다.") Integer diskQuotaGb,
		@Min(value = 0, message = "실행 시간 제한은 0 이상이어야 합니다.")
		@Max(value = 720, message = "실행 시간 제한은 720시간(30일) 이하여야 합니다.") Integer runTimeLimitHours,
		ComputeMode computeMode,
		Boolean practice,
		Boolean enabled) {
}
