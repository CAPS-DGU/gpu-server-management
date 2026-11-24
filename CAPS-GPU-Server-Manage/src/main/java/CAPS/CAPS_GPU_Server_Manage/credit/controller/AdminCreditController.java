package CAPS.CAPS_GPU_Server_Manage.credit.controller;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.AdminCreditTransactionRow;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.GrantRequest;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.GrantResult;
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 크레딧 API */
@Tag(name = ApiTags.ADMIN_CREDIT)
@RestController
@RequestMapping("/api/v1/admin/credits")
@RequiredArgsConstructor
public class AdminCreditController {

	private final CreditService creditService;

	@Operation(operationId = "adminGrantCredits", summary = "크레딧 부여와 조정", description = """
			`userIds`의 사용자마다 `amount`를 적용한다. 한 명이라도 조건에 맞지 않으면 아무에게도 적용하지 않는다.

			- 부여(`GRANT`)는 양수만, 조정(`ADJUST`)은 음수도 허용한다. 조정에는 사유(`memo`)가 필요하다.
			- 금액이 0이거나, 부여 금액이 음수이거나, 음수 조정으로 잔액이 0보다 작아지면 `400 INVALID_AMOUNT`를 반환한다.
			- 없는 사용자가 있으면 `404`, 승인 대기 계정이 있으면 `400 VALIDATION_FAILED`를 반환한다.""")
	@ApiErrors({ ErrorCode.INVALID_AMOUNT, ErrorCode.NOT_FOUND })
	@ApiResponse(responseCode = "201", description = "적용됨")
	@PostMapping("/grants")
	public ResponseEntity<GrantResult> grant(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody GrantRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(creditService.grant(admin.userId(), request));
	}

	@Operation(operationId = "adminListCreditTransactions", summary = "전체 크레딧 내역 조회", description = """
			모든 사용자의 부여, 조정, 사용 내역을 최신순으로 반환한다. 지정하지 않은 조건은 적용하지 않는다.""")
	@GetMapping("/transactions")
	public PageResponse<AdminCreditTransactionRow> transactions(
			@Parameter(description = "잔액이 바뀐 사용자의 학번이나 이름에 포함된 문자열") @RequestParam(required = false) String q,
			@RequestParam(required = false) Long userId,
			@RequestParam(required = false) CreditType type,
			@Parameter(description = "이 시각부터의 내역(이 시각 포함). ISO-8601 형식") @RequestParam(required = false) Instant from,
			@Parameter(description = "이 시각 전까지의 내역(이 시각 제외). ISO-8601 형식") @RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return creditService.search(new CreditSearchCondition(q, userId, type, from, to), PageQuery.of(page, size));
	}
}
