package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

@Schema(description = """
		인스턴스 상태 보고. 인스턴스의 상태가 바뀔 때마다 Runner가 한 번 보낸다.
		`status`에는 `PROVISIONING`, `RUNNING`, `STOPPED`, `REJECTED`, `FAILED`, `LOST` 중 하나를 보낸다.
		`occurredAt`은 상태가 실제로 바뀐 시각이며 과금 구간의 기준이 된다.
		`PROVISIONING`에는 `gpuIndex`(배치할 카드)가 있어야 하고, 가능하면 카드의 `gpuUuid`도 보낸다. `nodeId`는 생략할 수 있으며 보내면 보고하는 장비의 id여야 한다.
		카드를 여러 장 쓰는 인스턴스는 `gpuIndexes`와 `gpuUuids`에 모든 카드를 보낸다(첫 카드가 `gpuIndex`와 같다).
		`RUNNING`에는 `accessInfo`, 끝난 상태에는 `endReason`이 있어야 한다. `message`와 `exitCode`는 사유의 상세이며 생략할 수 있다.
		`REQUESTED`와 `STOPPING`은 백엔드가 정하는 상태라 보고할 수 없다(400).""")
public record StatusReport(
		@NotNull(message = "status를 보내 주세요.") InstanceStatus status,
		Long nodeId,
		Integer gpuIndex,
		String gpuUuid,
		java.util.List<Integer> gpuIndexes,
		java.util.List<String> gpuUuids,
		@Valid AccessInfo accessInfo,
		EndReason endReason,
		String message,
		Integer exitCode,
		@NotNull(message = "occurredAt을 보내 주세요.") Instant occurredAt) {

	@Schema(description = """
			사용자의 SSH와 웹 도구 접속을 이 인스턴스로 연결하는 데 사용하는 주소와 포트. 연결 방식이 정해지면 형식이 바뀔 수 있다.""")
	public record AccessInfo(String sshHost, Integer sshPort, Integer jupyterPort, Integer tensorboardPort) {
	}
}
