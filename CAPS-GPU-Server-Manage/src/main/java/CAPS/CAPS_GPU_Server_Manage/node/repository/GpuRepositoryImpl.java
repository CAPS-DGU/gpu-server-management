package CAPS.CAPS_GPU_Server_Manage.node.repository;

import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpuModel.gpuModel;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.querydsl.core.types.Predicate;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import lombok.RequiredArgsConstructor;

/** 삭제는 영속성 컨텍스트를 거치지 않고 바로 DB에 나간다. 부르는 쪽(Service)의 트랜잭션 안에서 실행된다. */
@RequiredArgsConstructor
public class GpuRepositoryImpl implements GpuRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public List<Gpu> findAllWithNodeAndModel(Long nodeId) {
		return select(nodeId == null ? null : gpu.node.id.eq(nodeId));
	}

	@Override
	public Optional<Gpu> findWithNodeAndModelById(Long gpuId) {
		return select(gpu.id.eq(gpuId)).stream().findFirst();
	}

	/** 조건이 null이면 전체를 읽는다. */
	private List<Gpu> select(Predicate condition) {
		return queryFactory
				.selectFrom(gpu)
				.join(gpu.node, node).fetchJoin()
				.join(gpu.model, gpuModel).fetchJoin()
				.where(condition)
				.orderBy(node.name.asc(), gpu.deviceIndex.asc())
				.fetch();
	}

	@Override
	public Optional<NodeStatus> findNodeStatusByGpuId(Long gpuId) {
		return Optional.ofNullable(queryFactory
				.select(node.status)
				.from(gpu)
				.join(gpu.node, node)
				.where(gpu.id.eq(gpuId))
				.fetchOne());
	}

	@Override
	public long deleteByNodeId(Long nodeId) {
		return queryFactory.delete(gpu)
				.where(gpu.node.id.eq(nodeId))
				.execute();
	}

	/**
	 * 인스턴스는 6단계에서 생긴다. 그때 instance를 카드로 묶어 설정값 + 여유분을 더해 채우고, 그 전에는 비어 있다(모두 0).
	 */
	@Override
	public Map<Long, Long> sumAllocatedMibByGpu() {
		return Map.of();
	}
}
