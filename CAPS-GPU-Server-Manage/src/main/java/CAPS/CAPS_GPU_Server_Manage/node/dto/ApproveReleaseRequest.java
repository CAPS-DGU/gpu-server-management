package CAPS.CAPS_GPU_Server_Manage.node.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = """
		승인할 Runner 릴리스. `bundleUrl`은 이 저장소 릴리스의 설치 묶음 주소여야 하고,
		`sha256`은 그 파일의 SHA-256(소문자 16진수 64자)이다.""")
public record ApproveReleaseRequest(
		@NotBlank(message = "버전을 입력해 주세요.")
		@Pattern(regexp = "^v\\d+\\.\\d+\\.\\d+(-[0-9A-Za-z.]+)?$", message = "버전은 v1.2.3 형식이어야 합니다.") String version,
		@NotBlank(message = "설치 묶음의 주소를 입력해 주세요.") @Size(max = 300, message = "주소가 너무 깁니다.") String bundleUrl,
		@NotBlank(message = "SHA-256을 입력해 주세요.")
		@Pattern(regexp = "^[0-9a-f]{64}$", message = "SHA-256은 소문자 16진수 64자여야 합니다.") String sha256) {
}
