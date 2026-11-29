package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		카드 한 장을 기준으로 계산한 한 티어의 값. `slots`는 이 카드에 지정한 자리 수(없으면 0), `used`는 그중 사용 중인 수다.
		`needMib`와 `sharePct`는 이 카드에서 자리 하나의 필요량과 풀 대비 비율이다.
		`maxSlots`는 이 카드를 이 티어로만 채울 때 들어가는 자리 수이며, 0이면 카드보다 큰 티어다.""")
public record TierMatch(int slots, int used, int needMib, BigDecimal sharePct, int maxSlots) {
}
