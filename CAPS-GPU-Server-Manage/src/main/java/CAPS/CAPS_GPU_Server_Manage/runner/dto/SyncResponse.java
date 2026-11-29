package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		Runner가 실제 상태와 비교해 맞출 기대 상태 전체. `nodes`는 등록 대기 장비를 제외한 모든 장비, `instances`는 모든 활성 인스턴스다.
		`smallerToleranceMib`는 자리의 필요량 합계가 풀에 들어가는지 검사할 때 자리마다 허용하는 오차(MiB)다.
		`images`는 활성화된 이미지이며 Runner가 장비마다 미리 내려받아 둔다.""")
public record SyncResponse(Instant serverTime, List<SyncNode> nodes, List<SyncInstance> instances,
		int smallerToleranceMib, List<GpuModelConstants> gpuModels, List<ImageRef> images) {

	@Schema(description = """
			카드 모델의 측정값. 인스턴스의 GPU 메모리 제한값은 `가용 크기 + lossMib`이고, 자리 하나의 필요량은 거기에 `marginMib`를 더한 값이다.""")
	public record GpuModelConstants(String name, int lossMib, int marginMib) {
	}

	/** 활성화된 이미지의 참조. Runner가 장비마다 미리 내려받아 둔다 */
	@Schema(name = "SyncImageRef")
	public record ImageRef(Long imageId, String reference) {
	}
}
