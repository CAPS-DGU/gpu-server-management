package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		VRAM 선택지의 종류. `SLICE`는 카드를 나눠 쓰는 것(정확한 가용 크기, 실행 시간 상한이 있다),
		`WHOLE`은 카드를 통째로 쓰는 것(`cardCount`장, 실행 시간 상한이 없다)이다.""")
public enum TierKind {
	SLICE,
	WHOLE
}
