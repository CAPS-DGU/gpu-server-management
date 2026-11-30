package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QGpuGrade.gpuGrade;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class TierRepositoryImpl implements TierRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	/** enabledOnly, practiceOnly 중 true인 조건만 적용한다. where()에 넘긴 null은 QueryDSL이 건너뛴다. */
	@Override
	public List<Tier> findAllInListOrder(boolean enabledOnly, boolean practiceOnly) {
		return queryFactory
				.selectFrom(tier)
				.leftJoin(tier.grade, gpuGrade).fetchJoin()
				.where(enabledOnly ? tier.enabled.isTrue() : null, practiceOnly ? tier.practice.isTrue() : null)
				.orderBy(gpuGrade.rank.asc().nullsLast(), tier.vramGib.asc(), tier.cardCount.asc(), tier.usableMib.asc(),
						tier.id.asc())
				.fetch();
	}

	@Override
	public List<Tier> findAllOptions() {
		return queryFactory
				.selectFrom(tier)
				.join(tier.grade, gpuGrade).fetchJoin()
				.orderBy(gpuGrade.rank.asc(), tier.vramGib.asc(), tier.cardCount.asc(), tier.id.asc())
				.fetch();
	}

	/** instance는 다른 도메인의 테이블이지만 읽기 전용 집계라 직접 조회한다. 아직 카드에 배치되지 않은 인스턴스(배치 전)도 센다. */
	@Override
	public Map<Long, Long> countActiveInstancesByTier() {
		NumberExpression<Long> count = instance.count();
		return queryFactory
				.select(instance.tier.id, count)
				.from(instance)
				.where(instance.status.in(InstanceStatus.ACTIVE))
				.groupBy(instance.tier.id)
				.fetch()
				.stream()
				.collect(Collectors.toMap(row -> row.get(instance.tier.id), row -> row.get(count)));
	}

	@Override
	public java.util.Set<Long> findUsedTierIds() {
		return new java.util.HashSet<>(queryFactory.select(instance.tier.id).distinct().from(instance).fetch());
	}
}
