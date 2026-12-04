package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		VRAM 선택지의 종류. `SLICE`는 카드를 나눠 쓰는 것(정확한 가용 크기),
		`WHOLE`은 카드를 통째로 쓰는 것(`cardCount`장)이다. 실행 시간 제한은 종류와 따로 선택지마다 정한다.""")
public enum TierKind {
	SLICE,
	WHOLE
}
