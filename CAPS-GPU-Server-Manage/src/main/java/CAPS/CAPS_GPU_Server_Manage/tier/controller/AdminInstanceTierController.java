package CAPS.CAPS_GPU_Server_Manage.tier.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.InstanceTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.InstanceTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.ModelRow;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.InstanceTierDtos.ModelTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.service.InstanceTierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 인스턴스 티어와 카드 모델의 티어(관리자) */
@Tag(name = ApiTags.ADMIN_TIER)
@RestController
@RequiredArgsConstructor
public class AdminInstanceTierController {

	private final InstanceTierService tierService;

	@Operation(operationId = "adminListInstanceTiers", summary = "인스턴스 티어 목록", description = """
			순위가 낮은 것부터. 티어의 카드 모델, VRAM 선택지(지금 상태 포함), 카드 수를 함께 돌려준다.""")
	@GetMapping("/api/v1/admin/instance-tiers")
	public List<InstanceTierResponse> list() {
		return tierService.list();
	}

	@Operation(operationId = "adminCreateInstanceTier", summary = "인스턴스 티어 만들기")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PostMapping("/api/v1/admin/instance-tiers")
	public ResponseEntity<InstanceTierResponse> create(@Valid @RequestBody InstanceTierRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(tierService.create(request));
	}

	@Operation(operationId = "adminUpdateInstanceTier", summary = "인스턴스 티어 수정", description = """
			이름과 요율을 바꾸면 선택지의 이름과 요율이 따라 바뀐다(이미 만든 인스턴스는 그대로). 규칙을 바꾸면 직접 정하지 않은 카드 모델의 티어를 다시 정한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@PatchMapping("/api/v1/admin/instance-tiers/{gradeId}")
	public InstanceTierResponse update(@PathVariable Long gradeId, @Valid @RequestBody InstanceTierRequest request) {
		return tierService.update(gradeId, request);
	}

	@Operation(operationId = "adminDeleteInstanceTier", summary = "인스턴스 티어 삭제", description = """
			VRAM 선택지가 있는 티어는 지울 수 없다(`409 INSTANCE_TIER_IN_USE`). 이 티어의 카드 모델은 이름 규칙을 다시 따른다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INSTANCE_TIER_IN_USE })
	@DeleteMapping("/api/v1/admin/instance-tiers/{gradeId}")
	public ResponseEntity<Void> delete(@PathVariable Long gradeId) {
		tierService.delete(gradeId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "adminListGpuModels", summary = "카드 모델 목록", description = "등록된 카드가 보고한 모델과 티어, 규칙이 정하는 티어, 카드 수.")
	@GetMapping("/api/v1/admin/gpu-models")
	public List<ModelRow> models() {
		return tierService.models();
	}

	@Operation(operationId = "adminChangeGpuModelTier", summary = "카드 모델의 티어 바꾸기", description = """
			`auto`가 `true`이면 이름 규칙을 따른다. 실행 중인 인스턴스는 그대로 두고 새로 배치할 때부터 새 티어를 따른다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PutMapping("/api/v1/admin/gpu-models/{modelId}/tier")
	public ResponseEntity<Void> changeModelTier(@PathVariable Long modelId, @RequestBody ModelTierRequest request) {
		tierService.changeModelTier(modelId, request.gradeId(), Boolean.TRUE.equals(request.auto()));
		return ResponseEntity.noContent().build();
	}
}
