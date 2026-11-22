package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary.TierRef;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

/**
 * 관리자 API의 인스턴스 응답(API 명세서 7.5). 소유자, 그리고 인스턴스가 배치된 장비와 카드를 포함한다.
 * node, gpu, vramLimitMib는 배치 전에는 null이고, computeLimitPct는 배치 전이거나 연산 제한을 끈 티어면 null이다.
 */
public record AdminInstanceRow(Long id, String name, String sshUsername, InstanceStatus status, EndReason endReason,
		String endMessage, Owner user, TierRef tier, PlacedNode node, PlacedGpu gpu, Integer vramLimitMib,
		Integer computeLimitPct, Instant createdAt, Instant startedAt, Instant endedAt) {

	/** 인스턴스 소유자 */
	public record Owner(Long id, String studentNo, String name) {

		static Owner from(User user) {
			return new Owner(user.getId(), user.getStudentNo(), user.getName());
		}
	}

	/** 인스턴스가 배치된 장비 */
	public record PlacedNode(Long id, String name) {
	}

	/** 인스턴스가 배치된 그래픽카드 */
	public record PlacedGpu(Long id, int deviceIndex) {
	}

	public static AdminInstanceRow from(Instance instance) {
		Gpu gpu = instance.getGpu();
		return new AdminInstanceRow(instance.getId(), instance.getName(), instance.getSshUsername(), instance.getStatus(),
				instance.getEndReason(), instance.getEndMessage(), Owner.from(instance.getUser()),
				TierRef.from(instance.getTier()),
				gpu == null ? null : new PlacedNode(gpu.getNode().getId(), gpu.getNode().getName()),
				gpu == null ? null : new PlacedGpu(gpu.getId(), gpu.getDeviceIndex()), instance.getVramLimitMib(),
				instance.getComputeLimitPct(), instance.getCreatedAt(), instance.getStartedAt(), instance.getEndedAt());
	}
}
