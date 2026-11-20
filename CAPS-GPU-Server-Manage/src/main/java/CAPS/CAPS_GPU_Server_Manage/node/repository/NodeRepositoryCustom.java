package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardSeat;

/** QueryDSL로 쓰는 장비 쿼리. 카드에 둔 자리와 사용 중인 수는 읽기 전용 집계라 tier·instance 도메인의 표를 여기서 바로 읽는다. */
public interface NodeRepositoryCustom {

	/** 모든 장비를 소유 연구실과 함께 읽는다. */
	List<Node> findAllWithLab();

	/** 그 장비의 카드에 둔 티어별 자리와 그 가운데 사용 중인 수. nodeId가 null이면 모든 장비의 것을 읽는다. */
	List<CardSeat> findCardSeats(Long nodeId);

	/** 그 카드들에 둔 티어별 자리 */
	List<CardSeat> findCardSeatsByGpuIds(Collection<Long> gpuIds);

	/** 장비 id마다 그 장비의 카드에 놓인 활성 인스턴스 수. 활성 인스턴스가 없는 장비는 들어 있지 않다. */
	Map<Long, Long> countActiveInstancesByNode();
}
