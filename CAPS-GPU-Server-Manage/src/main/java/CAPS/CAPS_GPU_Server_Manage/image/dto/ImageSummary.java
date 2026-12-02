package CAPS.CAPS_GPU_Server_Manage.image.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		사용자에게 반환하는 이미지. 이미지 주소(`reference`)는 포함하지 않는다. `isDefault`가 `true`인 이미지가 기본 이미지다.
		`osFamily`는 배포판을 묶는 값(`UBUNTU`, `DEBIAN`, `RHEL` 등), `osName`은 배포판 이름이다.
		`packages`가 `true`면 기본 패키지(Python, PyTorch, JupyterLab)가 들어 있고, `false`면 운영체제와 기본 도구만 있다.""")
public record ImageSummary(Long id, String name, ImageKind kind, String osFamily, String osName, boolean packages,
		String libraries, @JsonProperty("isDefault") boolean isDefault) {

	public static ImageSummary from(Image image) {
		return new ImageSummary(image.getId(), image.getName(), image.getKind(), image.getOsFamily(), image.getOsName(),
				image.isWithPackages(), image.getLibraries(), image.isDefaultImage());
	}
}
