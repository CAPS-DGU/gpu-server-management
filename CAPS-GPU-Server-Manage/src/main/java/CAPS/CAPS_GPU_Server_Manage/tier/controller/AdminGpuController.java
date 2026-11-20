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

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuCard;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.PutGpuTiersRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.service.GpuPlanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 그래픽카드 API. 카드를 나눈 결과를 다루므로 tier 도메인에 둔다(카드 자체는 node 도메인에 있다). */
@RestController
@RequestMapping("/api/v1/admin/gpus")
@RequiredArgsConstructor
public class AdminGpuController {

	private final GpuPlanService gpuPlanService;

	/** 그래픽카드 목록. 카드마다 정해 둔 자리와 지금 사용 중인 몫이 온다. nodeId를 주면 그 장비의 카드만 온다. */
	@GetMapping
	public List<GpuCard> list(@RequestParam(required = false) Long nodeId) {
		return gpuPlanService.list(nodeId);
	}

	/** 그 카드를 티어별 개수로 나눈다. 본문이 그 카드의 자리 전부가 된다. */
	@PutMapping("/{gpuId}/tiers")
	public GpuCard assign(@AuthenticationPrincipal AuthUser admin, @PathVariable Long gpuId,
			@Valid @RequestBody PutGpuTiersRequest request) {
		return gpuPlanService.assign(admin.userId(), gpuId, request);
	}
}
