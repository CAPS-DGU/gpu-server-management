package CAPS.CAPS_GPU_Server_Manage.event.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Severity;
import CAPS.CAPS_GPU_Server_Manage.event.dto.AdminEventRow;
import CAPS.CAPS_GPU_Server_Manage.event.dto.EventSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 관리자의 이벤트 API */
@Tag(name = ApiTags.ADMIN_EVENT)
@RestController
@RequestMapping("/api/v1/admin/events")
@RequiredArgsConstructor
public class AdminEventController {

	private final EventService eventService;

	@Operation(operationId = "adminListEvents", summary = "이벤트 피드 조회", description = """
			사용자 알림으로 전달되는 이벤트와 가입 신청, 장비의 보고 끊김과 재개를 최신순으로 반환한다. 지정하지 않은 조건은 적용하지 않는다.""")
	@GetMapping
	public PageResponse<AdminEventRow> list(
			@Parameter(description = "이벤트 종류. 여러 개 지정할 수 있다") @RequestParam(required = false) List<EventType> type,
			@RequestParam(required = false) Severity severity,
			@RequestParam(required = false) Long nodeId,
			@RequestParam(required = false) Long instanceId,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return eventService.search(new EventSearchCondition(type, severity, nodeId, instanceId),
				PageQuery.of(page, size));
	}
}
