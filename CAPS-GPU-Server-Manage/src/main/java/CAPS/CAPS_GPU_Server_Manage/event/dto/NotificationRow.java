package CAPS.CAPS_GPU_Server_Manage.event.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Severity;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		알림 하나. `instance`는 인스턴스에 관한 알림에만 있다(크레딧 부족 알림은 `null`).
		`unread`는 알림을 마지막으로 모두 읽음 처리한 시각보다 뒤에 생성된 알림이면 `true`다. 읽음 처리한 적이 없으면 모두 `true`다.""")
public record NotificationRow(Long id, EventType type, Severity severity, String message, InstanceRef instance,
		boolean unread, Instant createdAt) {

	/** 알림이 가리키는 인스턴스의 요약 정보. name은 인스턴스 이름이고 기본 인스턴스면 null이다 */
	@Schema(name = "EventInstanceRef")
	public record InstanceRef(Long id, String name, String sshUsername, CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason endReason) {

		static InstanceRef from(Instance instance) {
			return instance == null ? null
					: new InstanceRef(instance.getId(), instance.getName(), instance.getSshUsername(),
							instance.getEndReason());
		}
	}

	public static NotificationRow of(Event event, boolean unread) {
		return new NotificationRow(event.getId(), event.getType(), event.getSeverity(), event.getMessage(),
				InstanceRef.from(event.getInstance()), unread, event.getCreatedAt());
	}
}
