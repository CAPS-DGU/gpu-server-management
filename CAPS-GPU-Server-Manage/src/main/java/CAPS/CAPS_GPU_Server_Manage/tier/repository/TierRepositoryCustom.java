package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;

/** QueryDSL로 작성하는 티어 쿼리 */
public interface TierRepositoryCustom {

	/** 가용 크기가 큰 것부터, 같으면 이름순. enabledOnly면 활성화된 티어만, practiceOnly면 실습 티어만 조회한다. */
	List<Tier> findAllInListOrder(boolean enabledOnly, boolean practiceOnly);

	/**
	 * tierIds의 티어를 공유 잠금(FOR SHARE)으로 조회한다. 없는 id는 결과에 포함되지 않는다.
	 * 트랜잭션이 끝날 때까지 이 티어들의 크기는 바뀌지 않는다. 공유 잠금끼리는 서로 기다리지 않는다.
	 */
	List<Tier> findAllWithShareLock(Collection<Long> tierIds);

	/** 티어 id별 활성 인스턴스 수. 활성 인스턴스가 없는 티어는 결과에 포함되지 않는다. */
	Map<Long, Long> countActiveInstancesByTier();
}
