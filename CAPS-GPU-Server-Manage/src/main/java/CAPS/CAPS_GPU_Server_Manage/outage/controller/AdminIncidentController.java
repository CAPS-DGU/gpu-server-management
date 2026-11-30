package CAPS.CAPS_GPU_Server_Manage.outage.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.outage.dto.IncidentResponse;
import CAPS.CAPS_GPU_Server_Manage.outage.service.IncidentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** GPU 서버의 보고 끊김과 백엔드 재시작(관리자) */
@Tag(name = ApiTags.ADMIN_INCIDENT)
@RestController
@RequestMapping("/api/v1/admin/incidents")
@RequiredArgsConstructor
public class AdminIncidentController {

	private final IncidentService incidentService;

	@Operation(operationId = "adminListIncidents", summary = "끊김 기록",
			description = "`attention=true`면 확인하지 않았거나 진행 중인 것만. 아니면 최근 것. 시작이 늦은 것부터.")
	@GetMapping
	public List<IncidentResponse> list(@RequestParam(defaultValue = "false") boolean attention) {
		return incidentService.list(attention);
	}

	@Operation(operationId = "adminAcknowledgeIncident", summary = "확인 표시",
			description = "관리자 개요의 맨 위에서 내린다. 진행 중인 서버 끊김은 끝날 때까지 계속 보인다.")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PostMapping("/{incidentId}/acknowledge")
	public ResponseEntity<Void> acknowledge(@AuthenticationPrincipal AuthUser admin, @PathVariable String incidentId) {
		incidentService.acknowledge(incidentId, admin.userId());
		return ResponseEntity.noContent().build();
	}
}
