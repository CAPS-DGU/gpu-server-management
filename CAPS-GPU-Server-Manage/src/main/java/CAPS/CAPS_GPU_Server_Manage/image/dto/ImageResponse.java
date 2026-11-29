package CAPS.CAPS_GPU_Server_Manage.image.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonProperty;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 이미지 응답. `reference`는 이미지 주소, `builtAt`은 이미지를 마지막으로 빌드한 시각, `activeInstances`는 이 이미지를 사용하는 활성 인스턴스 수다.
		`libraries`와 `builtAt`은 입력하지 않았으면 `null`이다.""")
public record ImageResponse(Long id, String name, ImageKind kind, String reference, String libraries, Instant builtAt,
		@JsonProperty("isDefault") boolean isDefault, boolean enabled, long activeInstances) {

	public static ImageResponse of(Image image, long activeInstances) {
		return new ImageResponse(image.getId(), image.getName(), image.getKind(), image.getReference(),
				image.getLibraries(), image.getBuiltAt(), image.isDefaultImage(), image.isEnabled(), activeInstances);
	}
}
