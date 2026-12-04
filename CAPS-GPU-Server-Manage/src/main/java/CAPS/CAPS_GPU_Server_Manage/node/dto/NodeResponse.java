package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.time.Instant;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeUpdateState;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 장비 응답. `online`은 마지막 보고(`lastHeartbeatAt`)가 최근(기본 설정 30초 이내)에 있었는지를 나타낸다.
		`connectedAt`은 서버가 처음 연결된 시각, `reportedGpus`는 서버가 알려 준 카드 요약이다.
		`maxInstances`는 장비의 동시 인스턴스 상한, `activeInstances`는 이 장비의 카드에 배치된 활성 인스턴스 수다.
		등록 대기 장비는 `lab`, `registeredAt`, `calibratedAt`, `maxInstances`가 `null`이고 `gpus`와 `capacity`가 빈 배열이다.
		`tokenIssuedAt`은 장비별 토큰을 발급한 시각이며, 토큰이 없으면(초기화 뒤 Runner가 아직 연결하지 않았으면) `null`이다.
		`runnerVersion`은 Runner가 알려 준 버전, `updateState`는 자동 업데이트 상태(평소에는 `null`), `updateMessage`는 실패 사유이거나 마친 뒤에 남은 확인 사항(재부팅을 미룸 등),
		`lastUpdateAt`은 마지막으로 업데이트를 마친 시각이다. `updateState`가 있는 동안에는 새 인스턴스를 배치하지 않는다.""")
public record NodeResponse(Long id, String name, String host, LabRef lab, NodeStatus status, boolean online,
		Instant lastHeartbeatAt, Instant connectedAt, Instant registeredAt, Instant calibratedAt, String reportedGpus,
		Integer cpuCores, Integer ramMib, Integer diskGb, Integer maxInstances, String driverVersion,
		long activeInstances, List<NodeGpu> gpus, List<NodeCapacity> capacity, Instant tokenIssuedAt,
		String runnerVersion, NodeUpdateState updateState, String updateMessage, Instant updateStartedAt,
		Instant lastUpdateAt) {

	public static NodeResponse of(Node node, boolean online, long activeInstances, List<NodeGpu> gpus,
			List<NodeCapacity> capacity) {
		return new NodeResponse(node.getId(), node.getName(), node.getHost(), LabRef.from(node.getLab()),
				node.getStatus(), online, node.getLastHeartbeatAt(), node.getCreatedAt(), node.getRegisteredAt(),
				node.getCalibratedAt(), node.getReportedGpus(), node.getCpuCores(), node.getRamMib(), node.getDiskGb(),
				node.getMaxInstances(), node.getDriverVersion(), activeInstances, gpus, capacity, node.getTokenIssuedAt(),
				node.getRunnerVersion(), node.getUpdateState(), node.getUpdateMessage(), node.getUpdateStartedAt(),
				node.getLastUpdateAt());
	}
}
