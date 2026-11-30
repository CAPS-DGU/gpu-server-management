package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;

/** QueryDSL로 작성하는 티어 쿼리 */
public interface TierRepositoryCustom {

	/** 선택지 목록. 티어 순위, VRAM, 카드 수 순서이고 이전 크기(티어 없음)는 뒤에 온다. enabledOnly, practiceOnly 중 true인 조건만 적용한다 */
	List<Tier> findAllInListOrder(boolean enabledOnly, boolean practiceOnly);

	/** 티어가 있는 선택지 전체(꺼진 것 포함). 티어를 함께 조회한다 */
	List<Tier> findAllOptions();

	/** 선택지 id별 활성 인스턴스 수(배치 전 포함) */
	Map<Long, Long> countActiveInstancesByTier();

	/** 인스턴스가 한 번이라도 쓴 선택지의 id */
	java.util.Set<Long> findUsedTierIds();
}
