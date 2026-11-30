package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;

/** 비울 수 있는 필드가 없어 null은 "보내지 않음"과 같다. */
@Schema(description = """
		VRAM 선택지 수정. 본문에 넣은 필드만 바꾼다. 이름, VRAM, 종류, 카드 수, 요율은 바꿀 수 없다(요율은 티어에서 바꾼다).
		이미 만든 인스턴스의 값은 바뀌지 않는다.""")
public record UpdateTierRequest(
		@Min(value = 1, message = "디스크 할당량은 1GB 이상이어야 합니다.") Integer diskQuotaGb,
		ComputeMode computeMode,
		Boolean practice,
		Boolean enabled) {
}
