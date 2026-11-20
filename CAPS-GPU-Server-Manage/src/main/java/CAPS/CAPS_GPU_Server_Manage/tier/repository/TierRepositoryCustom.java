package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;

/** QueryDSL로 쓰는 티어 쿼리 */
public interface TierRepositoryCustom {

	/** 가용 크기가 큰 것부터, 같으면 이름순. enabledOnly면 노출 중인 티어만, practiceOnly면 실습 티어만 읽는다. */
	List<Tier> findAllInListOrder(boolean enabledOnly, boolean practiceOnly);

	/**
	 * 그 티어들을 함께 쓰는 잠금(FOR SHARE)으로 읽는다. 없는 id는 결과에서 빠진다.
	 * 트랜잭션이 끝날 때까지 이 티어들의 크기는 바뀌지 않는다. 같은 잠금끼리는 서로 기다리지 않는다.
	 */
	List<Tier> findAllWithShareLock(Collection<Long> tierIds);

	/** 티어 id마다의 활성 인스턴스 수. 활성 인스턴스가 없는 티어는 들어 있지 않다. */
	Map<Long, Long> countActiveInstancesByTier();
}
