package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * POST /internal/runner/instances/{instanceId}/status 요청(API 명세서 8.3).
 * 인스턴스의 상태가 바뀔 때마다 Runner가 한 번 보낸다.
 * status는 PROVISIONING, RUNNING, STOPPED, REJECTED, FAILED, LOST 중 하나다.
 * occurredAt은 실제로 발생한 시각이고 과금 구간의 기준이다. status에 따라 필요한 필드는 Service가 검사한다.
 * PROVISIONING이면 nodeId와 gpuIndex(배치 결과), RUNNING이면 accessInfo, 끝난 상태면 endReason이 있어야 한다.
 * message와 exitCode는 사유의 상세이고 없어도 된다.
 */
public record StatusReport(
		@NotNull(message = "status를 보내 주세요.") InstanceStatus status,
		Long nodeId,
		Integer gpuIndex,
		@Valid AccessInfo accessInfo,
		EndReason endReason,
		String message,
		Integer exitCode,
		@NotNull(message = "occurredAt을 보내 주세요.") Instant occurredAt) {

	/** 접근 계층이 이 인스턴스에 연결하는 경로. 형식은 접근 계층 도구가 정해지면 확정한다 */
	public record AccessInfo(String sshHost, Integer sshPort, Integer jupyterPort, Integer tensorboardPort) {
	}
}
