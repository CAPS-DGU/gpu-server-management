package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		다른 응답에 포함되는 장비 요약 정보. `online`은 최근에 보고가 있었는지를 나타낸다.""")
public record NodeRef(Long id, String name, NodeStatus status, boolean online, Instant lastHeartbeatAt) {

	public static NodeRef of(Node node, boolean online) {
		return new NodeRef(node.getId(), node.getName(), node.getStatus(), online, node.getLastHeartbeatAt());
	}
}
