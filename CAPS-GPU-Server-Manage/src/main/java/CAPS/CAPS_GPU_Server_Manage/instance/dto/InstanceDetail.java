package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary.TierRef;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		인스턴스 상세. 요약 응답에 종료 사유의 상세(`endMessage`), 이미지, 디스크 할당량, 사용한 크레딧, 웹 도구, 접속 방법을 추가한 것이다.
		`accruedCredit`은 실행을 시작했고 아직 끝나지 않았으면 지금까지, 끝났으면 끝난 시각까지 사용한 크레딧이다.
		`sshCommand`와 `connection`은 실행 중인 인스턴스를 소유자가 조회할 때만 있고 그 밖에는 `null`이다.
		`gpuMemory`는 실행 중인 인스턴스의 GPU 메모리 사용량(호스트 NVML 기준)이며, 끝났거나 보고된 적이 없으면 `null`이다.
		`endMessage`는 관리자에게는 항상 반환한다. 소유자에게는 관리자가 입력한 강제 종료 사유(`ADMIN_STOP`)와 시간 초과 안내(`RUNNER_TIMEOUT`)만 반환하고 그 밖의 사유에서는 `null`이다.""")
public record InstanceDetail(Long id, String name, String sshUsername, InstanceStatus status, EndReason endReason,
		String endMessage, TierRef tier, ImageRef image, int usableMib, int diskQuotaGb, BigDecimal creditPerHour,
		BigDecimal accruedCredit, Tools tools, String sshCommand, InstanceConnection connection,
		GpuMemoryUsage gpuMemory, Instant createdAt, Instant startedAt, Instant endedAt) {

	/** 인스턴스 응답에 포함되는 이미지 요약 정보 */
	public record ImageRef(Long id, String name, ImageKind kind) {

		static ImageRef from(Image image) {
			return new ImageRef(image.getId(), image.getName(), image.getKind());
		}
	}

	@Schema(description = """
			웹 도구가 켜져 있는지를 나타낸다.""")
	public record Tools(boolean jupyter, boolean tensorboard) {
	}

	public static InstanceDetail of(Instance instance, String endMessage, BigDecimal accruedCredit,
			InstanceConnection connection) {
		return new InstanceDetail(instance.getId(), instance.getName(), instance.getSshUsername(), instance.getStatus(),
				instance.getEndReason(), endMessage, TierRef.from(instance.getTier()),
				ImageRef.from(instance.getImage()), instance.getUsableMib(), instance.getDiskQuotaGb(),
				instance.getCreditPerHour(), accruedCredit,
				new Tools(instance.isJupyterEnabled(), instance.isTensorboardEnabled()),
				connection == null ? null : connection.sshCommand(), connection,
				instance.isActive() ? GpuMemoryUsage.of(instance) : null, instance.getCreatedAt(),
				instance.getStartedAt(), instance.getEndedAt());
	}
}
