package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.time.Instant;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;

/**
 * 관리자 API의 장비 응답(API 명세서 7.2). connectedAt은 서버가 처음 연결된 시각이다.
 * 등록 대기 장비는 lab, registeredAt, calibratedAt, maxInstances가 null이고 gpus와 capacity가 빈 배열이다.
 */
public record NodeResponse(Long id, String name, String host, LabRef lab, NodeStatus status, boolean online,
		Instant lastHeartbeatAt, Instant connectedAt, Instant registeredAt, Instant calibratedAt, String reportedGpus,
		Integer cpuCores, Integer ramMib, Integer diskGb, Integer maxInstances, String driverVersion,
		long activeInstances, List<NodeGpu> gpus, List<NodeCapacity> capacity) {

	public static NodeResponse of(Node node, boolean online, long activeInstances, List<NodeGpu> gpus,
			List<NodeCapacity> capacity) {
		return new NodeResponse(node.getId(), node.getName(), node.getHost(), LabRef.from(node.getLab()),
				node.getStatus(), online, node.getLastHeartbeatAt(), node.getCreatedAt(), node.getRegisteredAt(),
				node.getCalibratedAt(), node.getReportedGpus(), node.getCpuCores(), node.getRamMib(), node.getDiskGb(),
				node.getMaxInstances(), node.getDriverVersion(), activeInstances, gpus, capacity);
	}
}
