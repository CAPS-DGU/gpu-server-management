package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;

/** GET /admin/instances 의 필터 조건. 비운 필드는 조건으로 적용하지 않는다. statuses가 비어 있으면 종료된 인스턴스까지 모두 조회한다. */
public record InstanceSearchCondition(Long userId, Long tierId, Long nodeId, List<InstanceStatus> statuses) {
}
