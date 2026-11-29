package CAPS.CAPS_GPU_Server_Manage.roster.controller;

import java.net.URI;
import java.util.List;
import java.util.Map;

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

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.roster.dto.RosterEntryRow;
import CAPS.CAPS_GPU_Server_Manage.roster.dto.RosterRequest;
import CAPS.CAPS_GPU_Server_Manage.roster.dto.RosterResponse;
import CAPS.CAPS_GPU_Server_Manage.roster.service.RosterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 가입 명단(관리자) */
@Tag(name = ApiTags.ADMIN_USER)
@RestController
@RequestMapping("/api/v1/admin/rosters")
@RequiredArgsConstructor
public class AdminRosterController {

	private final RosterService rosterService;

	@Operation(operationId = "listRosters", summary = "가입 명단 목록", description = "최근에 만든 명단부터 반환한다.")
	@GetMapping
	public List<RosterResponse> list() {
		return rosterService.list();
	}

	@Operation(operationId = "createRoster", summary = "가입 명단 만들기", description = """
			명단에 있는 학번(과 이름)으로 가입하면 관리자를 기다리지 않고 명단의 역할, 소속, 시작 크레딧으로 승인한다.
			학번 형식이 아닌 행이 있으면 `400 VALIDATION_FAILED`(처음 몇 개를 메시지에 보여 준다).""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PostMapping
	public ResponseEntity<RosterResponse> create(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody RosterRequest request) {
		RosterResponse created = rosterService.create(me.userId(), request);
		return ResponseEntity.created(URI.create("/api/v1/admin/rosters/" + created.id())).body(created);
	}

	@Operation(operationId = "listRosterEntries", summary = "가입 명단의 사람들", description = "학번순. 가입해 승인된 사람은 그 계정이 함께 나온다.")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@GetMapping("/{rosterId}/entries")
	public PageResponse<RosterEntryRow> entries(@PathVariable Long rosterId,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return rosterService.entries(rosterId, PageQuery.of(page, size));
	}

	@Operation(operationId = "exportRoster", summary = "가입 명단의 반 보기(CSV)", description = """
			학번, 명단의 이름, 가입 여부, 계정 이름, 활성 인스턴스, 명단을 만든 뒤의 사용 시간과 쓴 크레딧. 엑셀에서 바로 열리도록 UTF-8 BOM이 붙어 있다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@GetMapping(value = "/{rosterId}/export.csv", produces = "text/csv;charset=UTF-8")
	public ResponseEntity<String> export(@PathVariable Long rosterId) {
		return ResponseEntity.ok()
				.header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"roster-" + rosterId + ".csv\"")
				.body(rosterService.exportCsv(rosterId));
	}

	@Operation(operationId = "approveWaitingOnRoster", summary = "명단에 있는 대기 계정 승인", description = """
			명단을 올리기 전에 가입해 승인을 기다리는 계정 중 이 명단과 맞는(학번, 이름) 계정을 모두 명단의 조건으로 승인한다.
			기한이 지난 명단이면 `400`.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PostMapping("/{rosterId}/approve-waiting")
	public Map<String, Integer> approveWaiting(@AuthenticationPrincipal AuthUser me, @PathVariable Long rosterId) {
		return Map.of("approved", rosterService.approveWaiting(me.userId(), rosterId));
	}

	@Operation(operationId = "deleteRoster", summary = "가입 명단 삭제", description = "이미 승인된 계정은 그대로 두고, 승인 경로(명단 이름)도 남는다.")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@DeleteMapping("/{rosterId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser me, @PathVariable Long rosterId) {
		rosterService.delete(me.userId(), rosterId);
		return ResponseEntity.noContent().build();
	}
}
