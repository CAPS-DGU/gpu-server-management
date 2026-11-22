package CAPS.CAPS_GPU_Server_Manage.event.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonRawValue;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Severity;
import CAPS.CAPS_GPU_Server_Manage.event.dto.NotificationRow.InstanceRef;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

/**
 * 관리자 이벤트 피드의 항목 하나(API 명세서 7.9). node, instance, user는 이벤트에 해당하는 것만 있고 나머지는 null이다.
 * payload는 종류마다 구조가 다른 상세 정보다. DB에 JSON으로 저장된 값을 그대로 출력하므로 응답에서는 문자열이 아니라 객체로 반환된다.
 */
public record AdminEventRow(Long id, EventType type, Severity severity, String message, NodeRef node,
		InstanceRef instance, UserRef user, @JsonRawValue String payload, Instant createdAt) {

	/** 관련 장비 */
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
