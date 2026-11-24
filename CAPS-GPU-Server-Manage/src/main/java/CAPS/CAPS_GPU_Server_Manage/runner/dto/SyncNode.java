package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		동기화 응답의 장비. 인스턴스는 `ACTIVE` 상태인 장비에만 배치한다.
		`gpus`는 측정된 카드이며 측정 전에는 빈 배열이다. `maxInstances`(장비의 동시 인스턴스 상한)는 `null`일 수 있다.""")
public record SyncNode(Long nodeId, String name, String host, NodeStatus status, Long labId, Integer maxInstances,
		List<SyncGpu> gpus) {
}
