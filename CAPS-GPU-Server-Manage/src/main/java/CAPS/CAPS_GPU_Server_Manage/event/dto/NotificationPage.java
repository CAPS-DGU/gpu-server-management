package CAPS.CAPS_GPU_Server_Manage.event.dto;

import java.util.List;

import org.springframework.data.domain.Page;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		내 알림 목록. 페이지 단위로 조회하는 목록의 형식에 읽지 않은 알림 수(`unreadCount`)를 추가한 것이다.
		`unreadCount`는 `unreadOnly`와 관계없이 읽지 않은 알림 전체의 수다.""")
public record NotificationPage(long unreadCount, List<NotificationRow> content, int page, int size,
		long totalElements, int totalPages) {

	public static NotificationPage of(long unreadCount, Page<NotificationRow> page) {
		return new NotificationPage(unreadCount, page.getContent(), page.getNumber(), page.getSize(),
				page.getTotalElements(), page.getTotalPages());
	}
}
