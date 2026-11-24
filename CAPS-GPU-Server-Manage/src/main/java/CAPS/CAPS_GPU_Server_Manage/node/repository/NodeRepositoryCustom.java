package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardSeat;

/**
 * QueryDSL로 작성하는 장비 쿼리.
 * 다른 도메인의 테이블은 원래 그 도메인의 Service를 거쳐 사용하지만, 읽기 전용 집계는 예외로 Repository에서 직접 조회한다.
 * 여기서는 카드에 지정한 자리와 사용 중인 수를 구하려고 tier와 instance 도메인의 테이블을 조회한다.
 */
public interface NodeRepositoryCustom {

	/** 모든 장비를 소유 연구실과 함께 조회한다. */
	List<Node> findAllWithLab();

	/** nodeId 장비의 카드에 지정한 티어별 자리와 그중 사용 중인 수. nodeId가 null이면 모든 장비의 자리를 조회한다. */
	List<CardSeat> findCardSeats(Long nodeId);

	/** gpuIds의 카드에 지정한 티어별 자리 */
	List<CardSeat> findCardSeatsByGpuIds(Collection<Long> gpuIds);

	/** 장비 id별 활성 인스턴스 수(카드에 배치된 것만 센다). 활성 인스턴스가 없는 장비는 결과에 포함되지 않는다. */
	Map<Long, Long> countActiveInstancesByNode();
}
