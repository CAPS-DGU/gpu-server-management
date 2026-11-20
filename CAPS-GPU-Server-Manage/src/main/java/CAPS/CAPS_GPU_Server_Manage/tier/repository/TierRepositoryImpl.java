package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/** 조건은 준 것만 건다. null을 돌려주는 조건은 QueryDSL이 건너뛴다. */
@RequiredArgsConstructor
public class TierRepositoryImpl implements TierRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public List<Tier> findAllInListOrder(boolean enabledOnly, boolean practiceOnly) {
		return queryFactory
				.selectFrom(tier)
				.where(enabledOnly ? tier.enabled.isTrue() : null, practiceOnly ? tier.practice.isTrue() : null)
				.orderBy(tier.usableMib.desc(), tier.name.asc(), tier.id.asc())
				.fetch();
	}

	/** 서로를 기다리다 멈추지 않게, 잠그는 순서는 언제나 id가 작은 쪽부터다 */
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

	/** 인스턴스는 6단계에서 생긴다. 그때 instance를 티어로 묶어 세어 채우고, 그 전에는 비어 있다(모두 0). */
	@Override
	public Map<Long, Long> countActiveInstancesByTier() {
		return Map.of();
	}
}
