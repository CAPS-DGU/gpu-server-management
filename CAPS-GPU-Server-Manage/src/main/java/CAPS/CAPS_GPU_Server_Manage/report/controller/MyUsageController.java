package CAPS.CAPS_GPU_Server_Manage.report.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport;
import CAPS.CAPS_GPU_Server_Manage.report.service.UsageReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 내 사용 내역 */
@Tag(name = ApiTags.ME)
@RestController
@RequiredArgsConstructor
public class MyUsageController {

	private final UsageReportService usageReportService;

	@Operation(operationId = "getMyUsage", summary = "내 사용 내역", description = """
			기간(서울 시간, 양 끝 포함, 최대 400일)과 실행 시간이 겹치는 내 인스턴스마다 기간 안의 실행 시간과 크레딧을 돌려준다.
			연구실 보고나 연구비 정산에 쓰는 사용 내역서의 원자료다. `gpus`와 `notStarted`는 비어 있다.
			기간이 잘못되었으면 `400 VALIDATION_FAILED`.""")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@GetMapping("/api/v1/users/me/usage")
	public UsageReport usage(@AuthenticationPrincipal AuthUser me,
			@Parameter(description = "시작일(포함)", example = "2026-11-01") @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@Parameter(description = "종료일(포함)", example = "2026-11-30") @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return usageReportService.usageOf(me.userId(), from, to);
	}
}
