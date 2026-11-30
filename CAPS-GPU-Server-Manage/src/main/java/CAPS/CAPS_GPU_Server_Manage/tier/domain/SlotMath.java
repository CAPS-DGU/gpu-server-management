package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 카드의 메모리 계산. 상태가 없어 어디서나 호출할 수 있다.
 * 들어가는지는 모두 MiB로 판정하고, %는 화면에 표시하는 값이다(소수 첫째 자리까지 반올림).
 */
public final class SlotMath {

	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	private SlotMath() {
	}

	/** 필요량. 자리 하나가 카드에서 차지하는 양이다: 가용 크기 + 카드 모델의 손실 + 여유분 */
	public static int needMib(int usableMib, int lossMib, int marginMib) {
		return usableMib + lossMib + marginMib;
	}

	/** 풀 대비 비율(%) */
	public static BigDecimal pct(long mib, int poolMib) {
		if (poolMib <= 0) {
			return BigDecimal.ZERO.setScale(1);
		}
		return BigDecimal.valueOf(mib).multiply(HUNDRED).divide(BigDecimal.valueOf(poolMib), 1, RoundingMode.HALF_UP);
	}

}
