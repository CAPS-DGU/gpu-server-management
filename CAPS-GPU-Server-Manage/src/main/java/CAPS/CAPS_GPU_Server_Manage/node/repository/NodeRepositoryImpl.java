package CAPS.CAPS_GPU_Server_Manage.node.repository;

import static CAPS.CAPS_GPU_Server_Manage.lab.domain.QLab.lab;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QGpuTier.gpuTier;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.querydsl.core.types.Predicate;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardSeat;
import lombok.RequiredArgsConstructor;

/**
 * 장비 목록과 카드별 자리. 자리는 읽기 전용 집계라 gpu_tier와 tier를 여기서 바로 읽는다.
 * 자리를 고치는 일은 tier 도메인의 Service가 맡는다.
 */
@RequiredArgsConstructor
public class NodeRepositoryImpl implements NodeRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public List<Node> findAllWithLab() {
		return queryFactory
				.selectFrom(node)
				.leftJoin(node.lab, lab).fetchJoin()
				.fetch();
	}

	@Override
	public List<CardSeat> findCardSeats(Long nodeId) {
		return selectCardSeats(nodeId == null ? null
				: gpuTier.id.gpuId.in(JPAExpressions.select(gpu.id).from(gpu).where(gpu.node.id.eq(nodeId))));
	}

	@Override
	public List<CardSeat> findCardSeatsByGpuIds(Collection<Long> gpuIds) {
		return gpuIds.isEmpty() ? List.of() : selectCardSeats(gpuTier.id.gpuId.in(gpuIds));
	}

	/** 조건이 null이면 전체를 읽는다. */
	private List<CardSeat> selectCardSeats(Predicate condition) {
		Map<SeatKey, Integer> used = countActiveInstancesBySeat();
		return queryFactory
				.select(gpuTier.id.gpuId, tier.id, tier.name, tier.color, tier.usableMib, tier.enabled, gpuTier.slots)
				.from(gpuTier)
				.join(tier).on(tier.id.eq(gpuTier.id.tierId))
				.where(condition)
				.fetch()
				.stream()
				.map(row -> new CardSeat(row.get(gpuTier.id.gpuId), row.get(tier.id), row.get(tier.name),
						row.get(tier.color), row.get(tier.usableMib), row.get(tier.enabled), row.get(gpuTier.slots),
						used.getOrDefault(new SeatKey(row.get(gpuTier.id.gpuId), row.get(tier.id)), 0)))
				.toList();
	}

	/** 카드와 티어의 짝 */
	private record SeatKey(Long gpuId, Long tierId) {
	}

	/**
	 * 카드·티어마다 그 카드에 놓인 그 티어의 활성 인스턴스 수(자리의 "사용 중").
	 * 인스턴스는 6단계에서 생긴다. 그때 instance를 카드와 티어로 묶어 세어 채우고, 그 전에는 비어 있다(모두 0).
	 */
	private Map<SeatKey, Integer> countActiveInstancesBySeat() {
		return Map.of();
	}

	/** 인스턴스는 6단계에서 생긴다. 그때 instance를 장비로 묶어 세어 채우고, 그 전에는 비어 있다(모두 0). */
	@Override
	public Map<Long, Long> countActiveInstancesByNode() {
		return Map.of();
	}
}
