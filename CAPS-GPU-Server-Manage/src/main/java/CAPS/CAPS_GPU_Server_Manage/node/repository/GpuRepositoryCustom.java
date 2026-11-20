package CAPS.CAPS_GPU_Server_Manage.node.repository;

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

	/** 그 카드가 달린 장비의 상태. 카드가 없으면 비어 있다. 카드를 읽어 두지 않고 상태만 볼 때 쓴다. */
	Optional<NodeStatus> findNodeStatusByGpuId(Long gpuId);

	/** 그 장비의 카드를 모두 지우고 지운 행 수를 돌려준다. 카드에 둔 자리(gpu_tier)는 DB가 함께 지운다. */
	long deleteByNodeId(Long nodeId);

	/** 카드 id마다 지금 사용 중인 몫(그 카드에 놓인 활성 인스턴스의 필요량)의 합. 비어 있는 카드는 들어 있지 않다. */
	Map<Long, Long> sumAllocatedMibByGpu();
}
