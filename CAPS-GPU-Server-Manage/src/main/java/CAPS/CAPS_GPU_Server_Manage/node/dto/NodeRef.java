package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;

/** 그래픽카드 응답에 포함되는 장비 요약 정보. 카드에 "운영 전", "비우는 중", "보고 중단"을 표시하는 데 사용한다. */
public record NodeRef(Long id, String name, NodeStatus status, boolean online, Instant lastHeartbeatAt) {

	public static NodeRef of(Node node, boolean online) {
		return new NodeRef(node.getId(), node.getName(), node.getStatus(), online, node.getLastHeartbeatAt());
	}
}
