package CAPS.CAPS_GPU_Server_Manage.account.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.account.dto.BatchPreview;
import CAPS.CAPS_GPU_Server_Manage.account.dto.BatchRequest;
import CAPS.CAPS_GPU_Server_Manage.account.dto.BatchResponse;
import CAPS.CAPS_GPU_Server_Manage.account.service.AccountBatchService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 명단 일괄 처리(관리자): 계정 만들기, 휴면, 활성화, 혜택 */
@Tag(name = ApiTags.ADMIN_ACCOUNT_BATCH)
@RestController
@RequestMapping("/api/v1/admin/account-batches")
@RequiredArgsConstructor
public class AdminAccountBatchController {

	private final AccountBatchService batchService;

	@Operation(operationId = "adminPreviewAccountBatch", summary = "명단 미리 보기", description = "아무것도 바꾸지 않고 줄마다 결과를 돌려준다.")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PostMapping("/preview")
	public BatchPreview preview(@Valid @RequestBody BatchRequest request) {
		return batchService.preview(request);
	}

	@Operation(operationId = "adminApplyAccountBatch", summary = "명단 적용", description = """
			미리 보기와 같은 판정을 다시 해서 적용하고 기록을 남긴다. 건너뛴 줄도 기록에 남는다.""")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PostMapping
	public ResponseEntity<BatchResponse> apply(@AuthenticationPrincipal AuthUser admin, @Valid @RequestBody BatchRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(batchService.apply(admin.userId(), request));
	}

	@Operation(operationId = "adminListAccountBatches", summary = "일괄 처리 기록", description = "최근 100개. 최신순.")
	@GetMapping
	public List<BatchResponse> list() {
		return batchService.history();
	}

	@Operation(operationId = "adminGetAccountBatch", summary = "일괄 처리 기록 하나", description = "줄마다의 결과를 포함한다.")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@GetMapping("/{batchId}")
	public BatchResponse get(@PathVariable Long batchId) {
		return batchService.get(batchId);
	}
}
