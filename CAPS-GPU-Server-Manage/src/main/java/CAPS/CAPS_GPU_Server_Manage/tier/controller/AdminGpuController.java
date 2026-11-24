package CAPS.CAPS_GPU_Server_Manage.tier.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuCard;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.PutGpuTiersRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.service.GpuPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 그래픽카드 API. 카드를 나눈 결과를 다루므로 tier 패키지에 둔다(카드 자체는 node 패키지에 있다). */
@Tag(name = ApiTags.ADMIN_GPU)
@RestController
@RequestMapping("/api/v1/admin/gpus")
@RequiredArgsConstructor
public class AdminGpuController {

	private final GpuPlanService gpuPlanService;

	@Operation(operationId = "adminListGpus", summary = "그래픽카드 목록 조회", description = """
			카드별로 지정한 자리와 사용 중인 양을 포함한다.""")
	@GetMapping
	public List<GpuCard> list(
			@Parameter(description = "지정하면 이 장비의 카드만 반환한다") @RequestParam(required = false) Long nodeId) {
		return gpuPlanService.list(nodeId);
	}

	@Operation(operationId = "adminAssignGpuTiers", summary = "카드 나누기", description = """
			카드에 티어별 자리 수를 지정한다. 본문의 내용으로 카드의 자리 구성 전체를 덮어쓴다.

			- 자리 하나의 필요량은 `티어의 가용 크기 + 카드 모델의 손실 + 여유분`이다. 필요량의 합계가 카드의 풀을 초과하면 `409 GPU_PLAN_TOO_LARGE`를 반환한다. 용량이 남는 구성은 그대로 저장한다.
			- 사용 중인 자리 수보다 적게 줄일 수 없다(`409 GPU_TIER_IN_USE`).
			- 자리의 연산 상한(`computeLimitPct`)은 입력하는 값이 아니다. 카드를 나눈 결과로 계산해 응답에 포함한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE, ErrorCode.GPU_PLAN_TOO_LARGE,
			ErrorCode.GPU_TIER_IN_USE })
	@PutMapping("/{gpuId}/tiers")
	public GpuCard assign(@AuthenticationPrincipal AuthUser admin, @PathVariable Long gpuId,
			@Valid @RequestBody PutGpuTiersRequest request) {
		return gpuPlanService.assign(admin.userId(), gpuId, request);
	}
}
