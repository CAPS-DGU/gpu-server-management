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
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 내 알림 API */
@Tag(name = ApiTags.NOTIFICATION)
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

	private final NotificationService notificationService;

	@Operation(operationId = "listMyNotifications", summary = "내 알림 목록 조회", description = """
			최신순으로 정렬하며, 읽지 않은 알림 수(`unreadCount`)를 포함한다.""")
	@GetMapping
	public NotificationPage list(@AuthenticationPrincipal AuthUser me,
			@Parameter(description = "`true`이면 읽지 않은 알림만 반환한다") @RequestParam(defaultValue = "false") boolean unreadOnly,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return notificationService.list(me.userId(), unreadOnly, PageQuery.of(page, size));
	}

	@Operation(operationId = "readAllNotifications", summary = "알림 모두 읽음 처리", description = """
			지금까지 생성된 알림을 모두 읽은 것으로 처리한다. 읽음 여부는 알림마다 저장하지 않고, 이 API를 마지막으로 호출한 시각 이후의 알림을 읽지 않은 알림으로 본다.""")
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/read")
	public ResponseEntity<Void> readAll(@AuthenticationPrincipal AuthUser me) {
		notificationService.markAllRead(me.userId());
		return ResponseEntity.noContent().build();
	}
}
