package CAPS.CAPS_GPU_Server_Manage.image.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.image.dto.ImageSummary;
import CAPS.CAPS_GPU_Server_Manage.image.service.ImageService;
import lombok.RequiredArgsConstructor;

/** 사용자용 이미지 API */
@RestController
@RequestMapping("/api/v1/images")
@RequiredArgsConstructor
public class ImageController {

	private final ImageService imageService;

	/** 인스턴스를 만들 때 선택할 수 있는 이미지. 활성화된 이미지만 포함하고, 기본 이미지가 맨 앞에 나온다. */
	@GetMapping
	public List<ImageSummary> list() {
		return imageService.listEnabled();
	}
}
