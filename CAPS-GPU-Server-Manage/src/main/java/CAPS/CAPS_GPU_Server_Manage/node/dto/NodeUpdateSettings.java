package CAPS.CAPS_GPU_Server_Manage.node.dto;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		장비 자동 업데이트 설정. `intervalHours`는 마지막 업데이트 뒤 이 시간이 지나고 장비가 비어 있으면 업데이트를
		시작하는 간격이다(0이면 끔). `approved`는 관리자가 승인한 Runner 릴리스이며, 없으면 Runner 프로그램은 바꾸지 않는다.""")
public record NodeUpdateSettings(int intervalHours, ApprovedRelease approved) {

	@Schema(description = "승인한 Runner 릴리스. `sha256`은 설치 묶음(tar.gz)의 SHA-256이며 Runner가 내려받은 뒤 비교한다.")
	public record ApprovedRelease(String version, String bundleUrl, String sha256, Instant approvedAt) {
	}
}
