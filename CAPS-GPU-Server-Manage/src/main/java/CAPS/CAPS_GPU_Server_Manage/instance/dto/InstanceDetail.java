package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.SystemOutcome;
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
		`endMessage`는 관리자에게는 항상 반환한다. 소유자에게는 관리자가 입력한 강제 종료 사유(`ADMIN_STOP`)와 시간 초과 안내(`RUNNER_TIMEOUT`)만 반환하고 그 밖의 사유에서는 `null`이다.
		`serverResponding`은 배치된 활성 인스턴스에서 GPU 서버가 제때 보고하고 있는지다(장비 화면의 online과 같은 기준). 배치 전이거나 끝난 인스턴스는 `null`이다.
		`false`이면 서버와 연락이 끊긴 것이며 인스턴스는 상태를 바꾸지 않는다(서버가 돌아오면 이어진다). `serverLastSeenAt`은 서버의 마지막 보고 시각이다.
		`lost`는 보고가 오래(기본 10분) 끊긴 활성 인스턴스(연락 끊김)인지다. `unbilledSeconds`는 보고가 끊겨 과금하지 않은 시간(초)이다.
		`stopsAt`은 실행 시간 제한이나 자동 중지 설정으로 저절로 중지될 시각이며 둘 다 없으면 `null`이다.
		`paidLab`은 이 실행의 사용분을 내는 연구실이며 사용자 자신의 크레딧에서 내면 `null`이다. `payEndsAt`은 구성원에서 빠져 연구실이 더 내지 않게 되는 시각이고, 그때 플랫폼이 중지한다.
		`systemStart`와 `systemEnd`는 이 실행을 시작할 때와 끝낼 때 시스템 변경 내용(sudo로 홈 밖에 설치하거나 바꾼 것)에 일어난 일이며,
		GPU 서버가 시스템을 보존하지 않는 인스턴스에서는 `null`이다. `systemStart`가 있으면 이 실행의 변경 내용은 중지할 때 저장된다.
		`settings`는 인스턴스 설정이며, 홈을 지웠거나 지우는 중인 인스턴스와 관리자가 조회한 다른 사용자의 인스턴스에서는 `null`이다.""")
public record InstanceDetail(Long id, String name, String sshUsername, InstanceStatus status, EndReason endReason,
		String endMessage, TierRef tier, ImageRef image, int usableMib, int diskQuotaGb, BigDecimal creditPerHour,
		BigDecimal accruedCredit, Tools tools, String sshCommand, InstanceConnection connection,
		GpuMemoryUsage gpuMemory, Boolean serverResponding, Instant serverLastSeenAt, Boolean lost, long unbilledSeconds,
		Instant stopsAt, InstanceSettings settings, SystemOutcome systemStart, SystemOutcome systemEnd,
		CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef paidLab, Instant payEndsAt, Instant createdAt, Instant startedAt, Instant endedAt) {

	/** 인스턴스 응답에 포함되는 이미지 요약 정보 */
	public record ImageRef(Long id, String name, ImageKind kind, String osName, boolean packages) {

		static ImageRef from(Image image) {
			return new ImageRef(image.getId(), image.getName(), image.getKind(), image.getOsName(), image.isWithPackages());
		}
	}

	@Schema(description = """
			웹 도구가 켜져 있는지를 나타낸다.""")
	public record Tools(boolean jupyter, boolean tensorboard) {
	}

	public static InstanceDetail of(Instance instance, String endMessage, BigDecimal accruedCredit,
			InstanceConnection connection, Boolean serverResponding, Boolean lost, long unbilledSeconds, Instant stopsAt,
			InstanceSettings settings) {
		return new InstanceDetail(instance.getId(), instance.getName(), instance.getSshUsername(), instance.getStatus(),
				instance.getEndReason(), endMessage, TierRef.from(instance.getTier()),
				ImageRef.from(instance.getImage()), instance.getUsableMib(), instance.getDiskQuotaGb(),
				instance.getCreditPerHour(), accruedCredit,
				new Tools(instance.isJupyterEnabled(), instance.isTensorboardEnabled()),
				connection == null ? null : connection.sshCommand(), connection,
				instance.isActive() ? GpuMemoryUsage.of(instance) : null, serverResponding,
				serverResponding == null ? null : instance.getGpu().getNode().getLastHeartbeatAt(), lost, unbilledSeconds,
				stopsAt, settings, instance.getSystemStart(), instance.getSystemEnd(),
				CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef.from(instance.getPaidLab()), instance.getPayEndsAt(), instance.getCreatedAt(),
				instance.getStartedAt(), instance.getEndedAt());
	}
}
