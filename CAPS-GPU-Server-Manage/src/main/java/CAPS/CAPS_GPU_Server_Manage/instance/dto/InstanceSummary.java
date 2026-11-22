package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;

/**
 * 인스턴스 요약 응답(API 명세서 5.3). 목록 조회와 종료 접수에서 반환한다.
 * usableMib와 creditPerHour는 만들 때 복사해 둔 값이다. 어느 그래픽카드에 배치됐는지는 사용자 응답에 넣지 않는다.
 * sshCommand는 실행 중(RUNNING)일 때만 있다.
 */
public record InstanceSummary(Long id, String name, String sshUsername, InstanceStatus status, EndReason endReason,
		TierRef tier, int usableMib, BigDecimal creditPerHour, String sshCommand, Instant createdAt, Instant startedAt,
		Instant endedAt) {

	/** 인스턴스 응답에 포함되는 티어 요약 정보. 화면은 배지에 이름과 색을 표시한다 */
	public record TierRef(Long id, String name, TierColor color) {

		public static TierRef from(Tier tier) {
			return new TierRef(tier.getId(), tier.getName(), tier.getColor());
		}
	}

	public static InstanceSummary of(Instance instance, String sshCommand) {
		return new InstanceSummary(instance.getId(), instance.getName(), instance.getSshUsername(), instance.getStatus(),
				instance.getEndReason(), TierRef.from(instance.getTier()), instance.getUsableMib(),
				instance.getCreditPerHour(), sshCommand, instance.getCreatedAt(), instance.getStartedAt(),
				instance.getEndedAt());
	}
}
