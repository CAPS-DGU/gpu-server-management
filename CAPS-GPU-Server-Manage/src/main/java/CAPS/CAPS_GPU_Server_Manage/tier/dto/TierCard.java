package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierKind;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 생성 화면의 VRAM 선택지 하나. 클래스 이름은 이전 이름(티어 카드)에서 왔다.
 */
@Schema(description = """
		사용자가 고를 수 있는 VRAM 선택지. 인스턴스를 만들 때 `id`를 `tierId`로 보낸다.
		`vramGib`는 메뉴의 VRAM(GB)이다. `SLICE`는 카드를 나눠 쓰며 가용 크기가 `usableMib`이고, `WHOLE`은 카드 `cardCount`장을 통째로 쓴다.
		`creditPerHour`는 시간당 요율, `room`은 지금 더 만들 수 있는 수, `hint`는 놓일 카드의 안내이며 받는 서버가 없으면 `null`이다.
		`runTimeLimitHours`는 한 번에 실행할 수 있는 시간이며 상한이 없으면(카드를 통째로 쓰는 선택지, 상한을 끈 경우) `null`이다.""")
public record TierCard(Long id, String name, CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor color, TierKind kind, int vramGib, int cardCount, int usableMib, int diskQuotaGb,
		BigDecimal creditPerHour, boolean practice, OptionState state, int room, CardHint hint,
		Integer runTimeLimitHours) {
}
