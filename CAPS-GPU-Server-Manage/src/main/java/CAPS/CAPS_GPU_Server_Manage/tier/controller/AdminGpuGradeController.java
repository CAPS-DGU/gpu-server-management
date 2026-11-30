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
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuGradeDtos.GradeRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuGradeDtos.GradeResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuGradeDtos.ModelGradeRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuGradeDtos.ModelRow;
import CAPS.CAPS_GPU_Server_Manage.tier.service.GpuGradeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 그래픽카드 등급과 카드 모델의 등급(관리자) */
@Tag(name = ApiTags.ADMIN_TIER)
@RestController
@RequiredArgsConstructor
public class AdminGpuGradeController {

	private final GpuGradeService gradeService;

	@Operation(operationId = "adminListGpuGrades", summary = "등급 목록", description = "순위가 낮은 것부터. 등급의 카드 모델과 크기를 함께 돌려준다.")
	@GetMapping("/api/v1/admin/gpu-grades")
	public List<GradeResponse> list() {
		return gradeService.list();
	}

	@Operation(operationId = "adminCreateGpuGrade", summary = "등급 만들기")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PostMapping("/api/v1/admin/gpu-grades")
	public ResponseEntity<GradeResponse> create(@Valid @RequestBody GradeRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(gradeService.create(request));
	}

	@Operation(operationId = "adminUpdateGpuGrade", summary = "등급 수정")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@PatchMapping("/api/v1/admin/gpu-grades/{gradeId}")
	public ResponseEntity<Void> update(@PathVariable Long gradeId, @Valid @RequestBody GradeRequest request) {
		gradeService.update(gradeId, request);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "adminDeleteGpuGrade", summary = "등급 삭제", description = "크기가 쓰는 등급은 지울 수 없다. 이 등급의 카드 모델은 등급 없음이 된다.")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@DeleteMapping("/api/v1/admin/gpu-grades/{gradeId}")
	public ResponseEntity<Void> delete(@PathVariable Long gradeId) {
		gradeService.delete(gradeId);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "adminListGpuModels", summary = "카드 모델 목록", description = "등록된 카드가 보고한 모델과 등급, 카드 수.")
	@GetMapping("/api/v1/admin/gpu-models")
	public List<ModelRow> models() {
		return gradeService.models();
	}

	@Operation(operationId = "adminChangeGpuModelGrade", summary = "카드 모델의 등급 바꾸기", description = """
			새 등급에 둘 수 없는 크기의 자리가 이 모델의 카드에 있으면 409 GPU_GRADE_NOT_ALLOWED.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.GPU_GRADE_NOT_ALLOWED })
	@PutMapping("/api/v1/admin/gpu-models/{modelId}/grade")
	public ResponseEntity<Void> changeModelGrade(@PathVariable Long modelId, @RequestBody ModelGradeRequest request) {
		gradeService.changeModelGrade(modelId, request.gradeId());
		return ResponseEntity.noContent().build();
	}
}
