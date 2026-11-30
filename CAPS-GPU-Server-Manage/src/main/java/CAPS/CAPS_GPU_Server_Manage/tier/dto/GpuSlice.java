package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.SlotMath;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		카드를 쓰고 있는 활성 인스턴스 하나. `name`은 인스턴스 이름이며 기본 인스턴스면 `null`이다.
		`debitMib`는 이 인스턴스가 카드의 풀에서 차지하는 양(나눠 쓰면 메모리 제한값 + 여유분, 통째로 쓰면 풀 전체), `sharePct`는 그 양의 풀 대비 비율이다.
		`whole`은 카드를 통째로 쓰는지, `cardCount`는 인스턴스가 쓰는 카드 수다. `computeLimitPct`는 연산 상한이며 없으면 `null`이다.""")
public record GpuSlice(Long instanceId, String name, String sshUsername, InstanceStatus status, SliceOwner user,
		String tierName, TierColor color, int debitMib, BigDecimal sharePct, int vramLimitMib, Integer computeLimitPct,
		boolean whole, int cardCount) {

	/** 인스턴스의 소유자 */
	public record SliceOwner(Long id, String studentNo, String name) {
	}

	public static GpuSlice of(CardUse card, CardUse.Occupant o) {
		int debit = card.debitOf(o);
		return new GpuSlice(o.instanceId(), o.name(), o.sshUsername(), o.status(),
				new SliceOwner(o.userId(), o.studentNo(), o.userName()), o.tierName(), o.color(), debit,
				SlotMath.pct(debit, card.poolMib()), o.vramLimitMib(), o.computeLimitPct(), o.whole(), o.cardCount());
	}
}
