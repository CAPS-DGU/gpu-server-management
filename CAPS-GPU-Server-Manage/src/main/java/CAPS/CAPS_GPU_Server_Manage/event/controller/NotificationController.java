package CAPS.CAPS_GPU_Server_Manage.event.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.event.dto.NotificationPage;
import CAPS.CAPS_GPU_Server_Manage.event.service.NotificationService;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import lombok.RequiredArgsConstructor;

/** 내 알림 API */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

	private final NotificationService notificationService;

	/** 내 알림 목록. 최신순이고, unreadOnly가 true면 읽지 않은 알림만 반환한다. */
	@GetMapping
	public NotificationPage list(@AuthenticationPrincipal AuthUser me,
			@RequestParam(defaultValue = "false") boolean unreadOnly,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return notificationService.list(me.userId(), unreadOnly, PageQuery.of(page, size));
	}

	/** 지금까지의 알림을 모두 읽음으로 처리한다. 알림 화면이 열릴 때 호출된다. */
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/read")
	public ResponseEntity<Void> readAll(@AuthenticationPrincipal AuthUser me) {
		notificationService.markAllRead(me.userId());
		return ResponseEntity.noContent().build();
	}
}
