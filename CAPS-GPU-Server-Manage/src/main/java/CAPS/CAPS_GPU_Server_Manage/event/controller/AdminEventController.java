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
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import lombok.RequiredArgsConstructor;

/** 관리자의 이벤트 API */
@RestController
@RequestMapping("/api/v1/admin/events")
@RequiredArgsConstructor
public class AdminEventController {

	private final EventService eventService;

	/** 이벤트 피드. 최신순이다. 비운 조건은 적용하지 않고, type은 여러 개를 지정할 수 있다. */
	@GetMapping
	public PageResponse<AdminEventRow> list(
			@RequestParam(required = false) List<EventType> type,
			@RequestParam(required = false) Severity severity,
			@RequestParam(required = false) Long nodeId,
			@RequestParam(required = false) Long instanceId,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return eventService.search(new EventSearchCondition(type, severity, nodeId, instanceId),
				PageQuery.of(page, size));
	}
}
