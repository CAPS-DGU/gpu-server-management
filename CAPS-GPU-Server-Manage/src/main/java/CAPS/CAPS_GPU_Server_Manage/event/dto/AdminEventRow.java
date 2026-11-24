package CAPS.CAPS_GPU_Server_Manage.event.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonRawValue;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Severity;
import CAPS.CAPS_GPU_Server_Manage.event.dto.NotificationRow.InstanceRef;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		이벤트 피드의 항목. `node`, `instance`, `user`는 이벤트와 관련된 것만 있고 나머지는 `null`이다.
		`payload`는 이벤트 종류마다 구조가 다른 상세 정보이며 JSON 객체로 반환한다.""")
public record AdminEventRow(Long id, EventType type, Severity severity, String message, NodeRef node,
		InstanceRef instance, UserRef user, @Schema(type = "object") @JsonRawValue String payload, Instant createdAt) {

	/** 관련 장비 */
	@Schema(name = "EventNodeRef")
	public record NodeRef(Long id, String name) {

		static NodeRef from(Node node) {
			return node == null ? null : new NodeRef(node.getId(), node.getName());
		}
	}

	/** 알림을 받은 사용자 */
	public record UserRef(Long id, String studentNo, String name) {

		static UserRef from(User user) {
			return user == null ? null : new UserRef(user.getId(), user.getStudentNo(), user.getName());
		}
	}

	public static AdminEventRow from(Event event) {
		return new AdminEventRow(event.getId(), event.getType(), event.getSeverity(), event.getMessage(),
				NodeRef.from(event.getNode()), InstanceRef.from(event.getInstance()), UserRef.from(event.getUser()),
				event.getPayload(), event.getCreatedAt());
	}
}
