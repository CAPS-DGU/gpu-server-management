package CAPS.CAPS_GPU_Server_Manage.image.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonProperty;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;

/** 관리자 API의 이미지 응답(API 명세서 7.8). activeInstances는 이 이미지를 사용 중인 인스턴스 수다. */
public record ImageResponse(Long id, String name, ImageKind kind, String reference, String libraries, Instant builtAt,
		@JsonProperty("isDefault") boolean isDefault, boolean enabled, long activeInstances) {

	public static ImageResponse of(Image image, long activeInstances) {
		return new ImageResponse(image.getId(), image.getName(), image.getKind(), image.getReference(),
				image.getLibraries(), image.getBuiltAt(), image.isDefaultImage(), image.isEnabled(), activeInstances);
	}
}
