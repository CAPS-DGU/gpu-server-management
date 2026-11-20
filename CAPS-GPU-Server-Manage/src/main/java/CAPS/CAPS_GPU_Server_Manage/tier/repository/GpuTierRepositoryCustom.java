package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuSlice;

/** QueryDSL로 쓰는 쿼리 */
public interface GpuTierRepositoryCustom {

	/** 그 티어의 자리를 둔 카드의 id. 작은 것부터 온다. */
	List<Long> findGpuIdsByTierId(Long tierId);

	/** 카드 id마다 그 카드에서 사용 중인 자리(활성 인스턴스). 비어 있는 카드는 들어 있지 않다. */
	Map<Long, List<GpuSlice>> findSlicesByGpu(Collection<Long> gpuIds);
}
