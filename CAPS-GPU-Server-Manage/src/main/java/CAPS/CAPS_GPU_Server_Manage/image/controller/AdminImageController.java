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

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.image.dto.CreateImageRequest;
import CAPS.CAPS_GPU_Server_Manage.image.dto.ImageResponse;
import CAPS.CAPS_GPU_Server_Manage.image.dto.UpdateImageRequest;
import CAPS.CAPS_GPU_Server_Manage.image.service.ImageService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 이미지 관리 API */
@RestController
@RequestMapping("/api/v1/admin/images")
@RequiredArgsConstructor
public class AdminImageController {

	private final ImageService imageService;

	/** 이미지 목록. 비활성화된 이미지도 포함하고, 기본 이미지가 맨 앞에 나온다. */
	@GetMapping
	public List<ImageResponse> list() {
		return imageService.listAll();
	}

	/** 이미지 추가 */
	@ApiResponse(responseCode = "201", description = "추가됨")
	@PostMapping
	public ResponseEntity<ImageResponse> create(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody CreateImageRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(imageService.create(admin.userId(), request));
	}

	/** 이미지 수정. 보낸 필드만 바뀐다. */
	@PatchMapping("/{imageId}")
	public ImageResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long imageId,
			@Valid @RequestBody UpdateImageRequest request) {
		return imageService.update(admin.userId(), imageId, request);
	}
}
