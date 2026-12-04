package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

/** 어느 그래픽카드에 배치됐는지는 사용자 응답에 넣지 않는다. */
@Schema(description = """
		인스턴스 요약. `name`은 인스턴스 이름이며 기본 인스턴스면 `null`이다. `sshUsername`은 접속 이름이다.
		`usableMib`와 `creditPerHour`는 생성 시점에 고정된 값이다.
		`endReason`은 종료를 요청하기 전에는 `null`이다. `sshCommand`는 실행 중(`RUNNING`)일 때만 있다.
		`startedAt`은 실행된 적이 없으면, `endedAt`은 끝나기 전에는 `null`이다.
		`serverResponding`은 배치된 활성 인스턴스에서 GPU 서버가 제때 보고하고 있는지이며, 배치 전이거나 끝난 인스턴스는 `null`이다.
		`lost`는 서버의 보고가 오래(기본 10분) 끊긴 활성 인스턴스(연락 끊김)인지다. 상태는 그대로이고 과금하지 않으며 동시 인스턴스 수에 세지 않는다.
		`imageId`는 사용한 이미지다(같은 이미지로 다시 시작할 때 쓴다).
		`stopsAt`은 실행 시간 제한이나 자동 중지 설정으로 저절로 중지될 시각이며, 둘 다 없거나 실행 중이 아니면 `null`이다.
		`paidLab`은 이 실행의 사용분을 내는 연구실이며 사용자 자신의 크레딧에서 내면 `null`이다. `payEndsAt`은 구성원에서 빠져 연구실이 더 내지 않게 되는 시각이고, 그때 플랫폼이 중지한다.
		`payPersonal`은 이 이름의 인스턴스 설정이며, 다음에 시작할 때 연구실 크레딧을 쓸 수 있어도 자신의 크레딧에서 내는지다.
		`memo`는 인스턴스 설정의 메모이며 없으면 `null`이다.
		`keepsSystem`은 이 실행에서 sudo로 홈 밖에 설치하거나 바꾼 것이 중지할 때 저장되는지다(GPU 서버가 시스템을 보존하는 인스턴스).
		`nextImageId`는 인스턴스 설정에서 다음에 시작할 때 쓰도록 고른 소프트웨어 이미지이며, 고르지 않았으면 `null`이다.""")
public record InstanceSummary(Long id, String name, String sshUsername, InstanceStatus status, EndReason endReason,
		TierRef tier, Long imageId, int usableMib, BigDecimal creditPerHour, String sshCommand, Boolean serverResponding, Boolean lost,
		Instant stopsAt, String memo, boolean keepsSystem, Long nextImageId, CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef paidLab,
		Instant payEndsAt, boolean payPersonal, Instant createdAt, Instant startedAt, Instant endedAt) {

	/**
	 * 인스턴스 응답에 포함되는 VRAM 선택지 요약 정보. 화면은 배지에 이름과 색을 표시한다.
	 * instanceTier는 인스턴스 티어 이름이며 이전 크기는 null이다. kind와 cardCount는 카드를 나눠 쓰는지와 카드 수다
	 */
	@Schema(name = "InstanceTierRef")
	public record TierRef(Long id, String name, TierColor color, String instanceTier,
			CAPS.CAPS_GPU_Server_Manage.tier.domain.TierKind kind, int cardCount) {

		public static TierRef from(Tier tier) {
			return new TierRef(tier.getId(), tier.getName(), tier.getColor(),
					tier.getGrade() == null ? null : tier.getGrade().getName(), tier.getKind(), tier.getCardCount());
		}
	}

	public static InstanceSummary of(Instance instance, String sshCommand, Boolean serverResponding, Boolean lost,
			Instant stopsAt, String memo, Long nextImageId, boolean payPersonal) {
		return new InstanceSummary(instance.getId(), instance.getName(), instance.getSshUsername(), instance.getStatus(),
				instance.getEndReason(), TierRef.from(instance.getTier()), instance.getImage().getId(), instance.getUsableMib(),
				instance.getCreditPerHour(), sshCommand, serverResponding, lost, stopsAt, memo, instance.getSystemStart() != null, nextImageId,
				CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef.from(instance.getPaidLab()), instance.getPayEndsAt(), payPersonal, instance.getCreatedAt(), instance.getStartedAt(),
				instance.getEndedAt());
	}
}
