package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		연결 보고와 측정 보고의 응답. 보고를 반영한 뒤의 장비 상태다.""")
public record NodeReply(Long nodeId, NodeStatus status) {
}
