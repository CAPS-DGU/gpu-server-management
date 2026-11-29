package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuSlice;

/** QueryDSL로 작성하는 쿼리 */
public interface GpuTierRepositoryCustom {

	/** tierId 티어의 자리를 지정한 카드의 id. 오름차순으로 반환한다. */
	List<Long> findGpuIdsByTierId(Long tierId);

	/** 카드 id별 사용 중인 자리(활성 인스턴스). 활성 인스턴스가 없는 카드는 결과에 포함되지 않는다. */
	Map<Long, List<GpuSlice>> findSlicesByGpu(Collection<Long> gpuIds);
}
