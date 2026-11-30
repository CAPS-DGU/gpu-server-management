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

	@Operation(operationId = "listTiers", summary = "인스턴스 티어와 VRAM 선택지 조회", description = """
			인스턴스 티어마다 켜진 VRAM 선택지와 지금 상태(`AVAILABLE`, `FULL`, `UNAVAILABLE`), 놓일 카드의 안내를 반환한다.
			수강생(`STUDENT`)에게는 실습 선택지만 반환한다.""")
	@GetMapping
	public TierListResponse list(@AuthenticationPrincipal AuthUser me) {
		return tierService.listForUser(me.role());
	}
}
