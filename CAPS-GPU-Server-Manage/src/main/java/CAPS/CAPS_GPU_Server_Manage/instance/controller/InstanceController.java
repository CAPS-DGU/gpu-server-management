package CAPS.CAPS_GPU_Server_Manage.instance.controller;

import java.net.URI;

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
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.CreateInstanceRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceDetail;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceScope;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSettings;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.UpdateInstanceSettingsRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceQueryService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceSettingService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 인스턴스 API */
@Tag(name = ApiTags.INSTANCE)
@RestController
@RequestMapping("/api/v1/instances")
@RequiredArgsConstructor
public class InstanceController {

	private static final String PATH = "/api/v1/instances/";

	private final InstanceService instanceService;
	private final InstanceQueryService instanceQueryService;
	private final InstanceSettingService instanceSettingService;

	@Operation(operationId = "listMyInstances", summary = "내 인스턴스 목록 조회", description = """
			최신순으로 정렬한다.""")
	@GetMapping
	public PageResponse<InstanceSummary> list(@AuthenticationPrincipal AuthUser me,
			@Parameter(description = "`active`: 활성 인스턴스만. `latest`: 활성 인스턴스 전부와, 접속 이름마다 가장 최근에 끝난 인스턴스 하나. `all`: 끝난 인스턴스까지 전부. 대소문자는 구분하지 않는다",
					schema = @Schema(allowableValues = { "active", "latest", "all" }, defaultValue = "active"))
			@RequestParam(required = false) String scope,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return instanceQueryService.listMine(me.userId(), InstanceScope.parse(scope), PageQuery.of(page, size));
	}

	@Operation(operationId = "createInstance", summary = "인스턴스 생성 요청", description = """
			요청을 접수하고 접수(`REQUESTED`) 상태의 인스턴스를 반환한다. 인스턴스는 Runner가 실행하므로, 이후 상태는 상세 조회로 확인한다.

			- `imageId`를 생략하면 기본 이미지를 사용한다.
			- `name`을 생략하면 이름 없는 기본 인스턴스가 된다. 활성 상태인 내 인스턴스와 이름이 같으면 `409 INSTANCE_NAME_DUPLICATED`를 반환한다. 끝난 인스턴스의 이름은 다시 사용할 수 있다.
			- 동시에 둘 수 있는 활성 인스턴스는 기본 설정에서 수강생 1개, 그 밖의 역할 3개다.
			- 크레딧 강제(`CREDIT_ENFORCE`)가 켜져 있으면 남은 크레딧이 없을 때 `409 INSUFFICIENT_CREDIT`을 반환하고, 실행 중에 크레딧을 다 쓰면 플랫폼이 인스턴스를 중지한다(`endReason`이 `CREDIT_EXHAUSTED`). 로컬 실행의 기본값은 꺼짐, 배포의 기본값은 켜짐이다.
			- 크기, 요율, 디스크 할당량, 이미지는 생성 시점의 값으로 고정된다. 티어나 이미지를 나중에 수정해도 바뀌지 않는다.
			- 없는 티어나 선택할 수 없는 이미지를 지정하면 `400 VALIDATION_FAILED`를 반환한다.""")
	@ApiErrors({ ErrorCode.TIER_NOT_ALLOWED, ErrorCode.NO_CAPACITY, ErrorCode.SERVER_MAINTENANCE,
			ErrorCode.INSTANCE_LIMIT_EXCEEDED, ErrorCode.INSTANCE_NAME_DUPLICATED, ErrorCode.INSUFFICIENT_CREDIT, ErrorCode.HOME_BEING_DELETED })
	@ApiResponse(responseCode = "201", description = "접수됨")
	@PostMapping
	public ResponseEntity<InstanceDetail> create(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody CreateInstanceRequest request) {
		InstanceDetail created = instanceService.create(me.userId(), request);
		return ResponseEntity.created(URI.create(PATH + created.id())).body(created);
	}

	@Operation(operationId = "getInstance", summary = "인스턴스 상세 조회", description = """
			다른 사용자의 인스턴스에는 `404`를 반환한다. 관리자는 모든 인스턴스를 조회할 수 있다.
			접속 방법(`sshCommand`, `connection`)은 실행 중인 인스턴스의 소유자에게만 반환한다. 그 밖에는 `null`이다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@GetMapping("/{instanceId}")
	public InstanceDetail get(@AuthenticationPrincipal AuthUser me, @PathVariable Long instanceId) {
		return instanceQueryService.get(me.userId(), me.role() == Role.ADMIN, instanceId);
	}

	@Operation(operationId = "stopInstance", summary = "인스턴스 종료 요청", description = """
			접수, 준비 중, 실행 중 상태의 인스턴스를 종료 중(`STOPPING`) 상태로 바꾼다. 인스턴스는 삭제되지 않고 종료됨(`STOPPED`) 상태로 남는다.
			이미 종료 중인 인스턴스에는 그대로 `202`를, 이미 끝난 인스턴스에는 `409 INVALID_INSTANCE_STATE`를 반환한다.
			자기 인스턴스만 종료할 수 있다. 관리자가 다른 사용자의 인스턴스를 종료할 때는 강제 종료 API를 사용한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_INSTANCE_STATE })
	@ApiResponse(responseCode = "202", description = "접수됨")
	@DeleteMapping("/{instanceId}")
	public ResponseEntity<InstanceSummary> stop(@AuthenticationPrincipal AuthUser me, @PathVariable Long instanceId) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(instanceService.stop(me.userId(), instanceId));
	}

	@Operation(operationId = "updateInstanceSettings", summary = "인스턴스 설정 수정", description = """
			메모, 삭제 방지, 자동 중지 시간을 바꾼다. 본문에 넣은 필드만 바꾸며 실행 중에도 바꿀 수 있다.
			설정은 접속 이름마다 하나라서 같은 이름으로 다시 시작해도 이어지고, 홈을 지우면 함께 지워진다.
			자동 중지 시간이 선택지의 실행 시간 제한보다 길거나, 실행 중인 인스턴스가 이미 그보다 오래 실행했으면 `400`이다.
			다른 사용자의 인스턴스와 홈을 지운 인스턴스에는 `404`를 반환한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@PatchMapping("/{instanceId}/settings")
	public InstanceSettings updateSettings(@AuthenticationPrincipal AuthUser me, @PathVariable Long instanceId,
			@Valid @RequestBody UpdateInstanceSettingsRequest request) {
		return instanceSettingService.update(me.userId(), instanceId, request);
	}
}
