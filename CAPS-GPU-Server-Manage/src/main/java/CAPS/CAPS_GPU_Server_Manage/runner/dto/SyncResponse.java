package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.time.Instant;
import java.util.List;

/**
 * GET /internal/runner/sync 응답(API 명세서 8.2). Runner가 실제 상태와 비교해 맞출 기대 상태 전체다.
 * nodes는 등록된 장비 전부(등록 대기 제외), instances는 활성 인스턴스 전부다.
 * smallerToleranceMib는 자리의 합을 검사할 때 자리마다 적용하는 허용치(app.tier.smaller-tolerance-mib)다.
 */
public record SyncResponse(Instant serverTime, List<SyncNode> nodes, List<SyncInstance> instances,
		int smallerToleranceMib, List<GpuModelConstants> gpuModels, List<ImageRef> images) {

	/** 모델별 측정 상수. 설정값은 가용 크기 + lossMib이고, 풀에서 차감하는 양은 거기에 marginMib를 더한 값이다 */
	public record GpuModelConstants(String name, int lossMib, int marginMib) {
	}

	/** 활성화된 이미지의 참조. Runner가 장비마다 미리 내려받아 둔다 */
	public record ImageRef(Long imageId, String reference) {
	}
}
