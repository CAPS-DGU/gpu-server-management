package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		카드에 배치된 활성 인스턴스 하나. `name`은 인스턴스 이름이며 기본 인스턴스면 `null`이다.
		`debitMib`는 이 인스턴스가 카드의 풀에서 차지하는 양(메모리 제한값 + 여유분), `sharePct`는 그 양의 풀 대비 비율, `vramLimitMib`는 인스턴스의 GPU 메모리 제한값이다.
		`computeLimitPct`는 배치될 때 적용된 연산 상한이며, 연산 제한을 끈 티어면 `null`이다.""")
public record GpuSlice(Long instanceId, String name, String sshUsername, InstanceStatus status, SliceOwner user,
		String tierName, TierColor color, int debitMib, BigDecimal sharePct, int vramLimitMib, Integer computeLimitPct) {

	/** 인스턴스의 소유자 */
	public record SliceOwner(Long id, String studentNo, String name) {
	}
}
