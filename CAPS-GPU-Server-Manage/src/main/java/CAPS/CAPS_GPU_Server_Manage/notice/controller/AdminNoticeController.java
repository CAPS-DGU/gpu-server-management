package CAPS.CAPS_GPU_Server_Manage.notice.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.NoticeRequest;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.NoticeResponse;
import CAPS.CAPS_GPU_Server_Manage.notice.service.NoticeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 공지(관리자) */
@Tag(name = ApiTags.ADMIN_NOTICE)
@RestController
@RequestMapping("/api/v1/admin/notices")
@RequiredArgsConstructor
public class AdminNoticeController {

	private final NoticeService noticeService;

	@Operation(operationId = "adminListNotices", summary = "공지 목록", description = "최근 100개. 시작 시각이 늦은 것부터.")
	@GetMapping
	public List<NoticeResponse> list() {
		return noticeService.adminList();
	}

	@Operation(operationId = "adminCreateNotice", summary = "공지 쓰기", description = "점검은 끝 시각이 필요하다. 시작 시각이 없으면 지금 게시한다.")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PostMapping
	public ResponseEntity<NoticeResponse> create(@AuthenticationPrincipal AuthUser admin, @Valid @RequestBody NoticeRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(noticeService.create(admin.userId(), request));
	}

	@Operation(operationId = "adminUpdateNotice", summary = "공지 수정", description = "제목, 내용, 시작·끝 시각을 바꾼다. 종류는 바꿀 수 없다.")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@PatchMapping("/{noticeId}")
	public NoticeResponse update(@PathVariable Long noticeId, @Valid @RequestBody NoticeRequest request) {
		return noticeService.update(noticeId, request);
	}

	@Operation(operationId = "adminResolveNotice", summary = "장애 해결 표시", description = "`resolved=false`면 해결을 취소한다. 장애 공지만 된다.")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@PostMapping("/{noticeId}/resolve")
	public NoticeResponse resolve(@PathVariable Long noticeId, @RequestParam(defaultValue = "true") boolean resolved) {
		return noticeService.resolve(noticeId, resolved);
	}

	@Operation(operationId = "adminDeleteNotice", summary = "공지 삭제")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@DeleteMapping("/{noticeId}")
	public ResponseEntity<Void> delete(@PathVariable Long noticeId) {
		noticeService.delete(noticeId);
		return ResponseEntity.noContent().build();
	}
}
