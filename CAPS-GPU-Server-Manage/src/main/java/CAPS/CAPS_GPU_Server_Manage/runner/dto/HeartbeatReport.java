package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * POST /internal/runner/heartbeat 요청(API 명세서 8.4). 장비가 응답하는지만 알린다. 권장 주기는 5초다.
 * reachable이 true인 장비만 마지막 보고 시각이 갱신된다.
 */
public record HeartbeatReport(
		Instant sentAt,
		@NotNull(message = "nodes를 보내 주세요.")
		List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") @Valid NodeBeat> nodes) {

	/** 장비 하나의 응답 여부 */
	public record NodeBeat(
			@NotNull(message = "nodeId를 보내 주세요.") Long nodeId,
			@NotNull(message = "reachable을 보내 주세요.") Boolean reachable) {
	}
}
