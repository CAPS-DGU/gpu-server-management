package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;

/**
 * 그래픽카드 응답에 포함되는, 사용 중인 자리 하나(카드에 배치된 활성 인스턴스. API 명세서 7.3).
 * debitMib는 몫의 차감량(설정값 + 여유분), vramLimitMib는 카드에 적용한 설정값,
 * computeLimitPct는 배치될 때 실제로 적용된 연산 상한이다(연산 제한을 끈 티어면 null).
 */
public record GpuSlice(Long instanceId, String name, String sshUsername, InstanceStatus status, SliceOwner user,
		String tierName, TierColor color, int debitMib, BigDecimal sharePct, int vramLimitMib, Integer computeLimitPct) {

	/** 인스턴스의 소유자 */
	public record SliceOwner(Long id, String studentNo, String name) {
	}
}
