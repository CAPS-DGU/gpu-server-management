package CAPS.CAPS_GPU_Server_Manage.node.repository;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpuModel.gpuModel;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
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
	 * 읽기 전용 집계라 instance를 여기서 바로 읽는다.
	 * 인스턴스 하나가 차지하는 몫은 그 카드에 건 설정값(instance.vram_limit_mib) + 그 카드 모델의 여유분이다.
	 */
	@Override
	public Map<Long, Long> sumAllocatedMibByGpu() {
		NumberExpression<Long> allocated = instance.vramLimitMib.add(gpuModel.marginMib).sumLong();
		return queryFactory
				.select(gpu.id, allocated)
				.from(instance)
				.join(instance.gpu, gpu)
				.join(gpu.model, gpuModel)
				.where(instance.status.in(InstanceStatus.ACTIVE))
				.groupBy(gpu.id)
				.fetch()
				.stream()
				.collect(Collectors.toMap(row -> row.get(gpu.id), row -> row.get(allocated)));
	}
}
