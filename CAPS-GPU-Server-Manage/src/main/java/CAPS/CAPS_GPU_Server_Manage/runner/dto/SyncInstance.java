package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		동기화 응답의 활성 인스턴스. `desired`는 Runner가 맞춰야 할 상태다.
		`placement`는 배치된 카드이며 배치 전(`REQUESTED`)에는 없다. 카드를 여러 장 쓰면 `placement.gpuIndexes`와 `gpuUuids`에 모든 카드가 있다(첫 카드가 `gpuIndex`). `createdAt`은 요청 시각이고, Runner는 먼저 온 요청부터 배치한다.
		`tunnelPort`는 배치될 때 정해지는 역방향 터널 포트(EC2 루프백)다. `notebookTunnelPort`는 JupyterLab의 터널 포트이며 노트북이 있는 인스턴스에만 있다.
		`spec`은 생성 시점의 사양이라 바뀌지 않고, `tools`와 `sshPublicKeys`는 실행 중에도 바뀔 수 있다.
		`stopReason`은 종료 중인 인스턴스에만 있으며(`USER_STOP`, `ADMIN_STOP`), Runner는 `STOPPED` 보고의 `endReason`으로 이 값을 그대로 보낸다.
		값이 없는 필드는 응답에 포함하지 않는다.""")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SyncInstance(Long instanceId, InstanceStatus status, Desired desired, Instant createdAt,
		Placement placement, Integer tunnelPort, Integer notebookTunnelPort, SyncSpec spec, Tools tools, List<String> sshPublicKeys,
		EndReason stopReason) {

	/** 배치된 카드 */
	@Schema(name = "SyncPlacement")
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Placement(Long nodeId, int gpuIndex, String gpuUuid, List<Integer> gpuIndexes, List<String> gpuUuids) {
	}

	/** 웹 도구 스위치 */
	public record Tools(boolean jupyter, boolean tensorboard) {
	}
}
