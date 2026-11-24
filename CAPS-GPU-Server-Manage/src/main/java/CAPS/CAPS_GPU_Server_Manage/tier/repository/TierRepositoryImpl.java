package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class TierRepositoryImpl implements TierRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	/** enabledOnly, practiceOnly 중 true인 조건만 적용한다. where()에 넘긴 null은 QueryDSL이 건너뛴다. */
	@Override
	public List<Tier> findAllInListOrder(boolean enabledOnly, boolean practiceOnly) {
		return queryFactory
				.selectFrom(tier)
				.where(enabledOnly ? tier.enabled.isTrue() : null, practiceOnly ? tier.practice.isTrue() : null)
				.orderBy(tier.usableMib.desc(), tier.name.asc(), tier.id.asc())
				.fetch();
	}

	/** 데드락을 피하려고 항상 id가 작은 행부터 잠근다 */
	@Override
	public List<Tier> findAllWithShareLock(Collection<Long> tierIds) {
		if (tierIds.isEmpty()) {
			return List.of();
		}
		return queryFactory
				.selectFrom(tier)
				.where(tier.id.in(tierIds))
				.orderBy(tier.id.asc())
				.setLockMode(LockModeType.PESSIMISTIC_READ)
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
}
