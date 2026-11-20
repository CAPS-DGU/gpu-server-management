package CAPS.CAPS_GPU_Server_Manage.event.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Severity;

/** GET /admin/events 의 거르는 조건. 비운 칸은 거르지 않는다. types가 비어 있으면 모든 종류가 나온다. */
public record EventSearchCondition(List<EventType> types, Severity severity, Long nodeId, Long instanceId) {
}
