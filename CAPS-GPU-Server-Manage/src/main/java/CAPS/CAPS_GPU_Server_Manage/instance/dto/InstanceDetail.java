package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary.TierRef;

/**
 * 인스턴스의 상세 표현(API 명세서 5.6). 요약에 종료 사유의 상세, 이미지, 디스크, 지금까지 쓴 크레딧, 웹 도구, 접속 방법을 더한 것이다.
 * accruedCredit은 실행 중이면 지금까지, 끝났으면 끝난 시각까지 쓴 크레딧이다. connection은 실행 중일 때만 있다.
 */
public record InstanceDetail(Long id, String name, String sshUsername, InstanceStatus status, EndReason endReason,
		String endMessage, TierRef tier, ImageRef image, int usableMib, int diskQuotaGb, BigDecimal creditPerHour,
		BigDecimal accruedCredit, Tools tools, String sshCommand, InstanceConnection connection, Instant createdAt,
		Instant startedAt, Instant endedAt) {

	/** 인스턴스 응답 안에 들어가는 이미지의 짧은 표현 */
	public record ImageRef(Long id, String name, ImageKind kind) {

		static ImageRef from(Image image) {
			return new ImageRef(image.getId(), image.getName(), image.getKind());
		}
	}

	/** 웹 도구 스위치 */
	public record Tools(boolean jupyter, boolean tensorboard) {
	}

	public static InstanceDetail of(Instance instance, BigDecimal accruedCredit, InstanceConnection connection) {
		return new InstanceDetail(instance.getId(), instance.getName(), instance.getSshUsername(), instance.getStatus(),
				instance.getEndReason(), instance.getEndMessage(), TierRef.from(instance.getTier()),
				ImageRef.from(instance.getImage()), instance.getUsableMib(), instance.getTier().getDiskQuotaGb(),
				instance.getCreditPerHour(), accruedCredit,
				new Tools(instance.isJupyterEnabled(), instance.isTensorboardEnabled()),
				connection == null ? null : connection.sshCommand(), connection, instance.getCreatedAt(),
				instance.getStartedAt(), instance.getEndedAt());
	}
}
