package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;

/** GET /admin/instances 의 거르는 조건. 비운 칸은 거르지 않는다. statuses가 비어 있으면 끝난 인스턴스까지 모두 나온다. */
public record InstanceSearchCondition(Long userId, Long tierId, Long nodeId, List<InstanceStatus> statuses) {
}
