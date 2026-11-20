package CAPS.CAPS_GPU_Server_Manage.event.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Severity;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;

/**
 * 내 알림의 한 줄(API 명세서 6.1). instance는 인스턴스의 알림에만 있다(크레딧 알림은 null).
 * unread는 알림을 마지막으로 모두 읽은 시각보다 뒤에 생긴 것인지다.
 */
public record NotificationRow(Long id, EventType type, Severity severity, String message, InstanceRef instance,
		boolean unread, Instant createdAt) {

	/** 알림이 가리키는 인스턴스의 짧은 표현. name은 인스턴스 이름이고 기본 인스턴스면 null이다 */
	public record InstanceRef(Long id, String name, String sshUsername) {

		static InstanceRef from(Instance instance) {
			return instance == null ? null
					: new InstanceRef(instance.getId(), instance.getName(), instance.getSshUsername());
		}
	}

	public static NotificationRow of(Event event, boolean unread) {
		return new NotificationRow(event.getId(), event.getType(), event.getSeverity(), event.getMessage(),
				InstanceRef.from(event.getInstance()), unread, event.getCreatedAt());
	}
}
