package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QGpuTier.gpuTier;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuSlice;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class GpuTierRepositoryImpl implements GpuTierRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public List<Long> findGpuIdsByTierId(Long tierId) {
		return queryFactory
				.select(gpuTier.id.gpuId)
				.from(gpuTier)
				.where(gpuTier.id.tierId.eq(tierId))
				.orderBy(gpuTier.id.gpuId.asc())
				.fetch();
	}

	/**
	 * 인스턴스는 6단계에서 생긴다. 그때 그 카드들에 놓인 활성 인스턴스를 사용자·티어와 함께 읽어 채우고,
	 * 그 전에는 비어 있다(사용 중인 자리 없음).
	 */
	@Override
	public Map<Long, List<GpuSlice>> findSlicesByGpu(Collection<Long> gpuIds) {
		return Map.of();
	}
}
