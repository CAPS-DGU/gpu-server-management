package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		Runner가 실제 상태와 비교해 맞출 기대 상태 전체. `nodes`는 등록 대기 장비를 제외한 모든 장비, `instances`는 모든 활성 인스턴스다.
		`smallerToleranceMib`는 자리의 필요량 합계가 풀에 들어가는지 검사할 때 자리마다 허용하는 오차(MiB)다.
		`images`는 활성화된 이미지이며 Runner가 장비마다 미리 내려받아 둔다.
		`homesToDelete`는 지워야 할 홈(접속 이름)이다. 쓰는 활성 인스턴스가 없고 보존 기간이 지났거나 소유자, 관리자가 삭제를 요청한 홈이다.
		NAS를 붙인 Runner 하나가 지우고 `/internal/runner/homes/{name}/deleted`로 알린다.
		`update`는 장비 자동 업데이트 계획이다.""")
public record SyncResponse(Instant serverTime, List<SyncNode> nodes, List<SyncInstance> instances,
		int smallerToleranceMib, List<GpuModelConstants> gpuModels, List<ImageRef> images, List<String> homesToDelete,
		UpdatePlan update) {

	@Schema(description = """
			카드 모델의 측정값. 인스턴스의 GPU 메모리 제한값은 `가용 크기 + lossMib`이고, 자리 하나의 필요량은 거기에 `marginMib`를 더한 값이다.""")
	public record GpuModelConstants(String name, int lossMib, int marginMib) {
	}

	@Schema(name = "SyncUpdatePlan", description = """
			장비 자동 업데이트 계획. `intervalHours`(0이면 끔)가 지났고 장비가 비어 있으면 Runner가 업데이트를 시작한다.
			`runnerVersion`, `bundleUrl`, `bundleSha256`은 관리자가 승인한 Runner 릴리스이며 없으면 `null`이다.
			`lastUpdateAt`은 이 장비가 마지막으로 업데이트를 마친 시각이다.""")
	public record UpdatePlan(int intervalHours, String runnerVersion, String bundleUrl, String bundleSha256,
			Instant lastUpdateAt) {
	}

	/** 활성화된 이미지의 참조. Runner가 장비마다 미리 내려받아 둔다 */
	@Schema(name = "SyncImageRef")
	public record ImageRef(Long imageId, String reference) {
	}
}
