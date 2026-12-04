package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		이 저장소의 릴리스 하나. `bundleUrl`은 Runner 설치 묶음(tar.gz)의 주소, `sha256`은 GitHub이 알려 준 그 파일의 SHA-256이다.
		둘 중 하나라도 `null`이면 설치 묶음이나 체크섬이 없는 릴리스여서 승인할 수 없다.""")
public record RunnerRelease(String version, Instant publishedAt, boolean prerelease, String bundleUrl, String sha256) {
}
