package CAPS.CAPS_GPU_Server_Manage.tier.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
import CAPS.CAPS_GPU_Server_Manage.tier.dto.AdminTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.CreateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.UpdateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.service.TierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 티어 관리 API */
@Tag(name = ApiTags.ADMIN_TIER)
@RestController
@RequestMapping("/api/v1/admin/tiers")
@RequiredArgsConstructor
public class AdminTierController {

	private final TierService tierService;

	@Operation(operationId = "adminListTiers", summary = "티어 목록 조회", description = """
			비활성화된 티어도 포함한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@GetMapping
	public List<AdminTierResponse> list(
			@Parameter(description = "지정하면 티어마다 이 카드를 기준으로 계산한 필요량과 최대 자리 수(`match`)를 포함한다") @RequestParam(required = false) Long gpuId) {
		return tierService.listAll(gpuId);
	}

	@Operation(operationId = "adminCreateTier", summary = "티어 추가", description = """
			`gpuId`를 지정하면 티어를 만들면서 그 카드에 자리를 `slots`개(생략하면 1개) 추가한다. 자리가 카드에 들어가지 않으면 티어도 만들지 않는다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE, ErrorCode.TIER_NAME_DUPLICATED,
			ErrorCode.GPU_PLAN_TOO_LARGE })
	@ApiResponse(responseCode = "201", description = "추가됨")
	@PostMapping
	public ResponseEntity<AdminTierResponse> create(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody CreateTierRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(tierService.create(admin.userId(), request));
	}

	@Operation(operationId = "adminUpdateTier", summary = "티어 수정", description = """
			본문에 넣은 필드만 변경한다. 이미 생성한 인스턴스의 크기와 요율은 바뀌지 않는다.
			가용 크기를 키워 자리가 들어가지 않게 되는 카드가 있으면 `409 GPU_PLAN_TOO_LARGE`를 반환한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.TIER_NAME_DUPLICATED, ErrorCode.GPU_PLAN_TOO_LARGE })
	@PatchMapping("/{tierId}")
	public AdminTierResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long tierId,
			@Valid @RequestBody UpdateTierRequest request) {
		return tierService.update(admin.userId(), tierId, request);
	}
}
