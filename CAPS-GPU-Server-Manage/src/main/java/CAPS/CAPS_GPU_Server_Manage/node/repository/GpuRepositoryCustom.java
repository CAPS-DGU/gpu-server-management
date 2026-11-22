package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;

/** QueryDSL로 작성하는 그래픽카드 쿼리 */
public interface GpuRepositoryCustom {

	/** 카드를 장비, 모델과 함께 조회한다. 장비 이름순, 그 안에서는 카드 번호순이다. nodeId가 null이면 전체를 조회한다. */
	List<Gpu> findAllWithNodeAndModel(Long nodeId);

	Optional<Gpu> findWithNodeAndModelById(Long gpuId);

	/**
	 * gpuIds의 카드 행을 잠그고 장비, 모델과 함께 조회한다. 없는 id의 카드는 결과에 포함되지 않는다.
	 * 트랜잭션이 끝날 때까지 같은 카드를 나누는 다른 요청은 여기서 기다린다.
	 * 들어가는지 확인하고 저장하는 사이에 카드의 계획이 바뀌지 않게 한다.
	 * 데드락이 발생하지 않게, 잠그는 순서는 항상 id가 작은 쪽부터다. 결과도 id순이다.
	 */
	List<Gpu> findAllWithLockByIds(Collection<Long> gpuIds);

	/** 카드가 속한 장비의 상태. 카드가 없으면 비어 있다. 카드 엔티티를 영속성 컨텍스트에 올리지 않고 상태만 확인할 때 사용한다. */
	Optional<NodeStatus> findNodeStatusByGpuId(Long gpuId);

	/** nodeId 장비의 카드를 모두 삭제하고 삭제한 행 수를 반환한다. 카드에 둔 자리(gpu_tier)는 DB가 함께 삭제한다. */
	long deleteByNodeId(Long nodeId);

	/** 카드 id별 현재 사용 중인 몫(카드에 배치된 활성 인스턴스의 필요량)의 합계. 비어 있는 카드는 결과에 포함되지 않는다. */
	Map<Long, Long> sumAllocatedMibByGpu();
}
