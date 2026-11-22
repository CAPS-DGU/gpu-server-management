package CAPS.CAPS_GPU_Server_Manage.event.dto;

import java.util.List;

import org.springframework.data.domain.Page;

/** GET /notifications 응답(API 명세서 6.1). 페이지 단위로 조회하는 목록에 읽지 않은 알림 수(unreadCount)를 추가한 형식이다 */
public record NotificationPage(long unreadCount, List<NotificationRow> content, int page, int size,
		long totalElements, int totalPages) {

	public static NotificationPage of(long unreadCount, Page<NotificationRow> page) {
		return new NotificationPage(unreadCount, page.getContent(), page.getNumber(), page.getSize(),
				page.getTotalElements(), page.getTotalPages());
	}
}
