package CAPS.CAPS_GPU_Server_Manage.tier.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierListResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.service.TierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 사용자용 티어 API */
@Tag(name = ApiTags.TIER)
@RestController
@RequestMapping("/api/v1/tiers")
@RequiredArgsConstructor
public class TierController {

	private final TierService tierService;

	@Operation(operationId = "listTiers", summary = "선택할 수 있는 티어 목록 조회", description = """
			활성화된 티어와 현재 자리 수(`totalSlots`, `availableSlots`)를 반환한다. 수강생(`STUDENT`)에게는 실습 티어만 반환한다.""")
	@GetMapping
	public TierListResponse list(@AuthenticationPrincipal AuthUser me) {
		return tierService.listForUser(me.role());
	}
}
