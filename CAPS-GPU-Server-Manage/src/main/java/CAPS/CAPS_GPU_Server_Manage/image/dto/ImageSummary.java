package CAPS.CAPS_GPU_Server_Manage.image.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;

/** 사용자에게 보이는 이미지(API 명세서 5.2). 레지스트리 주소는 내보내지 않는다. */
public record ImageSummary(Long id, String name, ImageKind kind, String libraries,
		@JsonProperty("isDefault") boolean isDefault) {

	public static ImageSummary from(Image image) {
		return new ImageSummary(image.getId(), image.getName(), image.getKind(), image.getLibraries(),
				image.isDefaultImage());
	}
}
