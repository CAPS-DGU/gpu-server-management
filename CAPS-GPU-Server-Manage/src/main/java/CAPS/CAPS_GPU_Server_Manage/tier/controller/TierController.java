package CAPS.CAPS_GPU_Server_Manage.tier.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.TierListResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.service.TierService;
import lombok.RequiredArgsConstructor;

/** 사용자용 티어 API */
@RestController
@RequestMapping("/api/v1/tiers")
@RequiredArgsConstructor
public class TierController {

	private final TierService tierService;

	/** 인스턴스를 만들 때 고를 수 있는 티어와 지금의 자리. 수강생에게는 실습 티어만 온다. */
	@GetMapping
	public TierListResponse list(@AuthenticationPrincipal AuthUser me) {
		return tierService.listForUser(me.role());
	}
}
