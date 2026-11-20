package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;

/**
 * 동기화 응답 안의 장비 하나. 인스턴스를 놓는 곳은 ACTIVE인 장비뿐이다.
 * gpus는 측정된 카드와 그 카드를 나눈 결과이고, 아직 측정하지 않은 장비는 빈 배열이다. maxInstances도 측정 전에는 null이다.
 */
public record SyncNode(Long nodeId, String name, String host, NodeStatus status, Long labId, Integer maxInstances,
		List<SyncGpu> gpus) {
}
