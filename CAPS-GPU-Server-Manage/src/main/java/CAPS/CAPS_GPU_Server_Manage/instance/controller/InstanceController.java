package CAPS.CAPS_GPU_Server_Manage.instance.controller;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.CreateInstanceRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceDetail;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceScope;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceQueryService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 인스턴스 API */
@RestController
@RequestMapping("/api/v1/instances")
@RequiredArgsConstructor
public class InstanceController {

	private static final String PATH = "/api/v1/instances/";

	private final InstanceService instanceService;
	private final InstanceQueryService instanceQueryService;

	/** 내 인스턴스 목록. 최신순이다. scope는 active(기본값), latest, all 중 하나다. */
	@GetMapping
	public PageResponse<InstanceSummary> list(@AuthenticationPrincipal AuthUser me,
			@RequestParam(required = false) String scope,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return instanceQueryService.listMine(me.userId(), InstanceScope.parse(scope), PageQuery.of(page, size));
	}

	/** 인스턴스 생성 접수. 접수 상태(REQUESTED)의 상세를 반환하고, 실제 실행은 Runner가 담당한다. */
	@ApiResponse(responseCode = "201", description = "접수됨")
	@PostMapping
	public ResponseEntity<InstanceDetail> create(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody CreateInstanceRequest request) {
		InstanceDetail created = instanceService.create(me.userId(), request);
		return ResponseEntity.created(URI.create(PATH + created.id())).body(created);
	}

	/** 인스턴스 상세. 다른 사용자의 인스턴스에는 404를 반환하고, 관리자는 모든 인스턴스를 조회할 수 있다. */
	@GetMapping("/{instanceId}")
	public InstanceDetail get(@AuthenticationPrincipal AuthUser me, @PathVariable Long instanceId) {
		return instanceQueryService.get(me.userId(), me.role() == Role.ADMIN, instanceId);
	}

	/** 인스턴스 종료 접수. 행은 삭제되지 않고 종료 중(STOPPING)을 거쳐 종료됨으로 남는다. */
	@ApiResponse(responseCode = "202", description = "접수됨")
	@DeleteMapping("/{instanceId}")
	public ResponseEntity<InstanceSummary> stop(@AuthenticationPrincipal AuthUser me, @PathVariable Long instanceId) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(instanceService.stop(me.userId(), instanceId));
	}
}
