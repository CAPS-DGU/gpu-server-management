package CAPS.CAPS_GPU_Server_Manage.credit.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSummary;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditTransactionRow;
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import lombok.RequiredArgsConstructor;

/** 내 크레딧 API */
@RestController
@RequestMapping("/api/v1/users/me/credits")
@RequiredArgsConstructor
public class CreditController {

	private final CreditService creditService;

	/** 내 잔액과 감소 속도. 화면이 열릴 때마다, 목록 화면에서는 몇 초마다 호출된다. */
	@GetMapping
	public CreditSummary summary(@AuthenticationPrincipal AuthUser me) {
		return creditService.summary(me.userId());
	}

	/** 내 크레딧 내역(부여, 조정, 사용). 최신순이다. */
	@GetMapping("/transactions")
	public PageResponse<CreditTransactionRow> transactions(@AuthenticationPrincipal AuthUser me,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return creditService.listMine(me.userId(), PageQuery.of(page, size));
	}
}
