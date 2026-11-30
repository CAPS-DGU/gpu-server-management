package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary.TierRef;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 인스턴스 응답. 소유자(`user`)와 인스턴스가 배치된 장비(`node`), 카드(`gpu`)를 포함한다.
		`node`, `gpu`, `vramLimitMib`(GPU 메모리 제한값)는 배치 전에는 `null`이다. `computeLimitPct`(연산 상한)는 배치 전이거나 연산 제한을 끈 티어면 `null`이다.
		`endMessage`는 종료 사유의 상세다. `gpuMemory`는 Runner가 잰 GPU 메모리 사용량이며 보고된 적이 없으면 `null`이다.
		`lost`는 서버의 보고가 오래(기본 10분) 끊긴 활성 인스턴스인지다(끝났거나 배치 전이면 `null`). `unbilledSeconds`는 보고가 끊겨 과금하지 않은 시간(초, 정산 후)이다.""")
public record AdminInstanceRow(Long id, String name, String sshUsername, InstanceStatus status, EndReason endReason,
		String endMessage, Owner user, TierRef tier, PlacedNode node, PlacedGpu gpu, Integer vramLimitMib,
		Integer computeLimitPct, GpuMemoryUsage gpuMemory, Boolean lost, long unbilledSeconds, Instant createdAt,
		Instant startedAt, Instant endedAt) {

	/** 인스턴스 소유자 */
	public record Owner(Long id, String studentNo, String name) {

		static Owner from(User user) {
			return new Owner(user.getId(), user.getStudentNo(), user.getName());
		}
	}

	/** 인스턴스가 배치된 장비 */
	public record PlacedNode(Long id, String name) {
	}

	/** 인스턴스가 배치된 그래픽카드(첫 카드). cardCount는 인스턴스가 쓰는 카드 수다 */
	public record PlacedGpu(Long id, int deviceIndex, int cardCount) {
	}

	public static AdminInstanceRow from(Instance instance) {
		return from(instance, null);
	}

	/** lostBefore: 서버의 마지막 보고가 이보다 앞이면 연락 끊김이다(null이면 판정하지 않는다) */
	public static AdminInstanceRow from(Instance instance, Instant lostBefore) {
		Gpu gpu = instance.getGpu();
		Boolean lost = lostBefore == null || !instance.isActive() || gpu == null ? null
				: gpu.getNode().getLastHeartbeatAt() != null && gpu.getNode().getLastHeartbeatAt().isBefore(lostBefore);
		return new AdminInstanceRow(instance.getId(), instance.getName(), instance.getSshUsername(), instance.getStatus(),
				instance.getEndReason(), instance.getEndMessage(), Owner.from(instance.getUser()),
				TierRef.from(instance.getTier()),
				gpu == null ? null : new PlacedNode(gpu.getNode().getId(), gpu.getNode().getName()),
				gpu == null ? null : new PlacedGpu(gpu.getId(), gpu.getDeviceIndex(),
						instance.getTier().isWhole() ? instance.getTier().getCardCount() : 1), instance.getVramLimitMib(),
				instance.getComputeLimitPct(), GpuMemoryUsage.of(instance), lost, instance.getUnbilledSeconds(),
				instance.getCreatedAt(), instance.getStartedAt(), instance.getEndedAt());
	}
}
