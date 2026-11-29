package CAPS.CAPS_GPU_Server_Manage.report.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.report.dto.UsageReport;
import CAPS.CAPS_GPU_Server_Manage.report.service.UsageReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 사용 보고서(관리자) */
@Tag(name = ApiTags.ADMIN_REPORT)
@RestController
@RequestMapping("/api/v1/admin/reports")
@RequiredArgsConstructor
public class AdminReportController {

	private final UsageReportService usageReportService;

	@Operation(operationId = "getUsageReport", summary = "기간 사용 보고서", description = """
			기간(서울 시간, 양 끝 포함, 최대 400일)과 실행 시간이 겹치는 인스턴스별 사용 시간·크레딧과, 자리를 내주는 카드별 등록·끊김 시간,
			자리가 없어 시작하지 못한 요청 수를 돌려준다. 학과 회의나 연구실 보고에 쓰는 사용 현황 화면의 원자료다.
			기간이 잘못되었으면 `400 VALIDATION_FAILED`.""")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@GetMapping("/usage")
	public UsageReport usage(
			@Parameter(description = "시작일(포함)", example = "2026-11-01") @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@Parameter(description = "종료일(포함)", example = "2026-11-30") @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return usageReportService.usage(from, to);
	}
}
