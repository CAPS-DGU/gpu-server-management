package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** null은 "보내지 않음"이다. 실행 시간 제한은 0을 보내 없앤다. */
@Schema(description = """
		VRAM 선택지 수정. 본문에 넣은 필드만 바꾼다. 이름, VRAM, 종류, 카드 수, 요율은 바꿀 수 없다(요율은 티어에서 바꾼다).
		`runTimeLimitHours`는 실행 시간 제한(시간)이며 0을 보내면 제한이 없어진다.
		이미 만든 인스턴스의 값은 바뀌지 않는다. 실행 시간 제한만은 실행 중인 인스턴스에도 다음 확인(1분 안)부터 적용된다.""")
public record UpdateTierRequest(
		@Min(value = 1, message = "디스크 할당량은 1GB 이상이어야 합니다.") Integer diskQuotaGb,
		@Min(value = 0, message = "실행 시간 제한은 0 이상이어야 합니다.")
		@Max(value = 720, message = "실행 시간 제한은 720시간(30일) 이하여야 합니다.") Integer runTimeLimitHours,
		ComputeMode computeMode,
		Boolean practice,
		Boolean enabled) {
}
