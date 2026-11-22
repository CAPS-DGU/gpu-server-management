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
import CAPS.CAPS_GPU_Server_Manage.global.request.PageQuery;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 크레딧 API */
@RestController
@RequestMapping("/api/v1/admin/credits")
@RequiredArgsConstructor
public class AdminCreditController {

	private final CreditService creditService;

	/** 한 명 또는 여러 명에게 부여하거나 조정한다. 한 명이라도 검증에 실패하면 아무에게도 적용하지 않는다. */
	@ApiResponse(responseCode = "201", description = "적용됨")
	@PostMapping("/grants")
	public ResponseEntity<GrantResult> grant(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody GrantRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(creditService.grant(admin.userId(), request));
	}

	/**
	 * 크레딧 내역(부여, 조정, 사용). 최신순이고 비운 조건은 적용하지 않는다.
	 * q는 학번이나 이름에 포함된 문자열, from과 to는 ISO-8601 시각이며 from부터 to 전까지의 내역을 조회한다.
	 */
	@GetMapping("/transactions")
	public PageResponse<AdminCreditTransactionRow> transactions(
			@RequestParam(required = false) String q,
			@RequestParam(required = false) Long userId,
			@RequestParam(required = false) CreditType type,
			@RequestParam(required = false) Instant from,
			@RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = PageQuery.DEFAULT_PAGE) int page,
			@RequestParam(defaultValue = PageQuery.DEFAULT_SIZE) int size) {
		return creditService.search(new CreditSearchCondition(q, userId, type, from, to), PageQuery.of(page, size));
	}
}
