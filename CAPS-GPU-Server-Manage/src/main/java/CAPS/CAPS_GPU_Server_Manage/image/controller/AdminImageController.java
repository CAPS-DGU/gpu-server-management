package CAPS.CAPS_GPU_Server_Manage.image.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.image.dto.CreateImageRequest;
import CAPS.CAPS_GPU_Server_Manage.image.dto.ImageResponse;
import CAPS.CAPS_GPU_Server_Manage.image.dto.UpdateImageRequest;
import CAPS.CAPS_GPU_Server_Manage.image.service.ImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 이미지 관리 API */
@Tag(name = ApiTags.ADMIN_IMAGE)
@RestController
@RequestMapping("/api/v1/admin/images")
@RequiredArgsConstructor
public class AdminImageController {

	private final ImageService imageService;

	@Operation(operationId = "adminListImages", summary = "이미지 목록 조회", description = """
			비활성화된 이미지도 포함하며 기본 이미지가 맨 앞에 나온다.""")
	@GetMapping
	public List<ImageResponse> list() {
		return imageService.listAll();
	}

	@Operation(operationId = "adminCreateImage", summary = "이미지 추가", description = """
			처음 만든 이미지는 기본 이미지로 지정된다. `isDefault`를 `true`로 보내면 기본 이미지가 새 이미지로 바뀐다.
			기본 이미지는 활성화된 상태여야 한다. 처음 만드는 이미지나 `isDefault`가 `true`인 이미지를 `enabled: false`로 보내면 `400 VALIDATION_FAILED`를 반환한다.""")
	@ApiResponse(responseCode = "201", description = "추가됨")
	@PostMapping
	public ResponseEntity<ImageResponse> create(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody CreateImageRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(imageService.create(admin.userId(), request));
	}

	@Operation(operationId = "adminUpdateImage", summary = "이미지 수정", description = """
			본문에 넣은 필드만 변경한다. `libraries`와 `builtAt`을 `null`로 보내면 값이 삭제된다.
			기본 이미지는 하나만 지정할 수 있고 활성화된 상태여야 한다. 기본 이미지를 비활성화하거나 기본 지정을 해제하는 요청에는 `400 VALIDATION_FAILED`를 반환한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PatchMapping("/{imageId}")
	public ImageResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long imageId,
			@Valid @RequestBody UpdateImageRequest request) {
		return imageService.update(admin.userId(), imageId, request);
	}
}
