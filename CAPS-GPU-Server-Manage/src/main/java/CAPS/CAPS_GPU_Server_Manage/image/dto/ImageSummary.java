package CAPS.CAPS_GPU_Server_Manage.image.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		사용자에게 반환하는 이미지. 이미지 주소(`reference`)는 포함하지 않는다. `isDefault`가 `true`인 이미지가 기본 이미지다.""")
public record ImageSummary(Long id, String name, ImageKind kind, String libraries,
		@JsonProperty("isDefault") boolean isDefault) {

	public static ImageSummary from(Image image) {
		return new ImageSummary(image.getId(), image.getName(), image.getKind(), image.getLibraries(),
				image.isDefaultImage());
	}
}
