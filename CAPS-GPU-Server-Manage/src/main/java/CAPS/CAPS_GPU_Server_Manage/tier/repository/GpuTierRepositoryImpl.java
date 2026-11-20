package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpuModel.gpuModel;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QGpuTier.gpuTier;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.SlotMath;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuSlice;
import lombok.RequiredArgsConstructor;

/** 사용 중인 자리는 읽기 전용 집계라 instance와 그 주인(users), 카드(gpu)를 여기서 바로 읽는다. */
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

	/** 카드마다 놓인 순서(인스턴스 id순)대로 온다. */
	@Override
	public Map<Long, List<GpuSlice>> findSlicesByGpu(Collection<Long> gpuIds) {
		if (gpuIds.isEmpty()) {
			return Map.of();
		}
		List<Tuple> rows = queryFactory
				.select(gpu.id, gpu.poolMib, gpuModel.marginMib, instance.id, instance.name, instance.sshUsername,
						instance.status, instance.vramLimitMib, instance.computeLimitPct, user.id, user.studentNo,
						user.name, tier.name, tier.color)
				.from(instance)
				.join(instance.gpu, gpu)
				.join(gpu.model, gpuModel)
				.join(instance.user, user)
				.join(instance.tier, tier)
				.where(gpu.id.in(gpuIds), instance.status.in(InstanceStatus.ACTIVE))
				.orderBy(gpu.id.asc(), instance.id.asc())
				.fetch();
		return rows.stream().collect(Collectors.groupingBy(row -> row.get(gpu.id), LinkedHashMap::new,
				Collectors.mapping(GpuTierRepositoryImpl::toSlice, Collectors.toList())));
	}

	/** 그 몫의 차감량은 그 카드에 건 설정값 + 그 카드 모델의 여유분이고, 비율은 그 카드의 풀에 대한 것이다. */
	private static GpuSlice toSlice(Tuple row) {
		int vramLimitMib = row.get(instance.vramLimitMib);
		int debitMib = vramLimitMib + row.get(gpuModel.marginMib);
		return new GpuSlice(row.get(instance.id), row.get(instance.name), row.get(instance.sshUsername),
				row.get(instance.status),
				new GpuSlice.SliceOwner(row.get(user.id), row.get(user.studentNo), row.get(user.name)),
				row.get(tier.name), row.get(tier.color), debitMib, SlotMath.pct(debitMib, row.get(gpu.poolMib)),
				vramLimitMib, row.get(instance.computeLimitPct));
	}
}
