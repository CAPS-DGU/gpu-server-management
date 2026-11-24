package CAPS.CAPS_GPU_Server_Manage.credit.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSummary;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditTransactionRow;
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 내 크레딧 API */
@Tag(name = ApiTags.CREDIT)
@RestController
@RequestMapping("/api/v1/users/me/credits")
@RequiredArgsConstructor
public class CreditController {

	private final CreditService creditService;

	@Operation(operationId = "getMyCredits", summary = "내 크레딧 조회", description = """
			추정 잔액, 정산된 잔액, 시간당 사용량, 남은 시간을 반환한다.
			사용분은 인스턴스가 종료될 때 한 번에 정산한다. 그래서 인스턴스가 실행 중일 때는 추정 잔액(`balance`)이 정산된 잔액(`settledBalance`)보다 작다.""")
	@GetMapping
	public CreditSummary summary(@AuthenticationPrincipal AuthUser me) {
		return creditService.summary(me.userId());
	}

	@Operation(operationId = "listMyCreditTransactions", summary = "내 크레딧 내역 조회", description = """
			부여, 조정, 사용 내역을 최신순으로 반환한다.""")
	@GetMapping("/transactions")
	public PageResponse<CreditTransactionRow> transactions(@AuthenticationPrincipal AuthUser me,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return creditService.listMine(me.userId(), PageQuery.of(page, size));
	}
}
