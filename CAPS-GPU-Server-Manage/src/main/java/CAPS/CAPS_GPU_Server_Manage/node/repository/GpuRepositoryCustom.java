package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;

/** QueryDSL로 쓰는 그래픽카드 쿼리 */
public interface GpuRepositoryCustom {

	/** 카드를 장비·모델과 함께 읽는다. 장비 이름순, 그 안에서는 카드 번호순이다. nodeId가 null이면 전부 읽는다. */
	List<Gpu> findAllWithNodeAndModel(Long nodeId);

	Optional<Gpu> findWithNodeAndModelById(Long gpuId);

	/**
	 * 그 카드들의 행을 잠그고 장비·모델과 함께 읽는다. 없는 id의 카드는 결과에 없다.
	 * 트랜잭션이 끝날 때까지 같은 카드를 나누는 다른 요청은 여기서 기다린다. 들어가는지 확인하고 저장하는 사이에 그 카드의 계획이 바뀌지 않게 한다.
	 * 서로를 기다리다 멈추지 않게, 잠그는 순서는 언제나 id가 작은 쪽부터다. 결과도 id순이다.
	 */
	List<Gpu> findAllWithLockByIds(Collection<Long> gpuIds);

	/** 그 카드가 달린 장비의 상태. 카드가 없으면 비어 있다. 카드를 읽어 두지 않고 상태만 볼 때 쓴다. */
	Optional<NodeStatus> findNodeStatusByGpuId(Long gpuId);

	/** 그 장비의 카드를 모두 지우고 지운 행 수를 돌려준다. 카드에 둔 자리(gpu_tier)는 DB가 함께 지운다. */
	long deleteByNodeId(Long nodeId);

	/** 카드 id마다 지금 사용 중인 몫(그 카드에 놓인 활성 인스턴스의 필요량)의 합. 비어 있는 카드는 들어 있지 않다. */
	Map<Long, Long> sumAllocatedMibByGpu();
}
