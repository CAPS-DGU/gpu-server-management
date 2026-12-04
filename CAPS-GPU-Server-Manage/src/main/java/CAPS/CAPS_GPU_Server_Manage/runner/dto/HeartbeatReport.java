package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = """
		하트비트 보고. 장비가 응답하는지 알린다. 권장 주기는 5초다.
		`reachable`이 `true`인 장비만 마지막 보고 시각을 갱신한다. 장비별 토큰으로 보내므로 자기 장비의 항목만 반영하고 나머지는 건너뛴다.
		`cards`는 카드 상태(배치에 쓸 수 없으면 `available: false`와 이유), `instances`는 인스턴스의 GPU 메모리 사용량(호스트 NVML 기준)이다. 둘 다 생략할 수 있다.""")
public record HeartbeatReport(
		Instant sentAt,
		@NotNull(message = "nodes를 보내 주세요.")
		List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") @Valid NodeBeat> nodes) {

	/**
	 * 장비 하나의 응답 여부, 카드 상태, 인스턴스 사용량. runnerStartedAt(runner 프로그램이 시작한 시각)과
	 * bootedAt(서버가 부팅한 시각)은 생략할 수 있고, 보고가 끊겼다가 다시 올 때 원인(runner 재시작, 서버 재시작, 연결 끊김)을 가리는 데 쓴다.
	 */
	public record NodeBeat(
			@NotNull(message = "nodeId를 보내 주세요.") Long nodeId,
			@NotNull(message = "reachable을 보내 주세요.") Boolean reachable,
			List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") @Valid CardBeat> cards,
			List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") @Valid InstanceBeat> instances,
			Instant runnerStartedAt,
			Instant bootedAt,
			@Size(max = 40, message = "runnerVersion은 40자까지 보낼 수 있습니다.") String runnerVersion) {

		public NodeBeat(Long nodeId, Boolean reachable) {
			this(nodeId, reachable, null, null, null, null, null);
		}

		public NodeBeat(Long nodeId, Boolean reachable, List<CardBeat> cards, List<InstanceBeat> instances) {
			this(nodeId, reachable, cards, instances, null, null, null);
		}
	}

	/**
	 * 카드 하나의 상태. `available`이 `false`이면 `reason`에 이유를 담는다
	 * (`XID`, `EXTERNAL_PROCESS`, `OVER_SHARE`, `NEEDS_CALIBRATION`, `OPERATOR` 등).
	 */
	@Schema(name = "HeartbeatCard")
	public record CardBeat(
			@NotNull(message = "index를 보내 주세요.") Integer index,
			String uuid,
			@NotNull(message = "available을 보내 주세요.") Boolean available,
			@Size(max = 30, message = "reason은 30자까지 보낼 수 있습니다.") String reason) {
	}

	/** 인스턴스 하나의 GPU 메모리 사용량(MiB, 호스트 NVML 기준)과, NAS 홈을 마운트했으면 홈의 사용량과 크기(MiB) */
	@Schema(name = "HeartbeatInstance")
	public record InstanceBeat(
			@NotNull(message = "instanceId를 보내 주세요.") Long instanceId,
			Integer usedMib,
			Integer peakMib,
			Integer homeUsedMib,
			Integer homeTotalMib) {
	}
}
