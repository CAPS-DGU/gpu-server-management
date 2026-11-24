package CAPS.CAPS_GPU_Server_Manage.node.repository;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpuModel.gpuModel;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;

import java.util.Collection;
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
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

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

	/**
	 * 카드가 몇 장이든 쿼리는 두 개다. 먼저 카드 행만 id순으로 잠그고, 그다음에 장비와 모델을 한 번에 조회해 채운다.
	 * 한 쿼리로 묶지 않는 것은 잠금을 카드 행에만 걸기 위해서다. 두 번째 쿼리는 장비와 모델만 채우므로, 카드의 값은 첫 쿼리가 잠그면서 읽은 값이다.
	 */
	@Override
	public List<Gpu> findAllWithLockByIds(Collection<Long> gpuIds) {
		if (gpuIds.isEmpty()) {
			return List.of();
		}
		List<Gpu> locked = queryFactory
				.selectFrom(gpu)
				.where(gpu.id.in(gpuIds))
				.orderBy(gpu.id.asc())
				.setLockMode(LockModeType.PESSIMISTIC_WRITE)
				.fetch();
		// 같은 카드가 영속성 컨텍스트에 이미 있으므로, 이 조회는 카드의 장비와 모델을 채우기만 한다
		queryFactory
				.selectFrom(gpu)
				.join(gpu.node, node).fetchJoin()
				.join(gpu.model, gpuModel).fetchJoin()
				.where(gpu.id.in(gpuIds))
				.fetch();
		return locked;
	}

	/** 조건이 null이면 전체를 조회한다. */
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

	/** 삭제 쿼리는 영속성 컨텍스트를 거치지 않고 DB에서 바로 실행된다. 호출하는 쪽(Service)의 트랜잭션 안에서 실행된다. */
	@Override
	public long deleteByNodeId(Long nodeId) {
		return queryFactory.delete(gpu)
				.where(gpu.node.id.eq(nodeId))
				.execute();
	}

	/**
	 * instance는 다른 도메인의 테이블이지만 읽기 전용 집계라 직접 조회한다.
	 * 인스턴스 하나가 사용 중인 양은 메모리 제한값(instance.vram_limit_mib) + 카드 모델의 여유분이다.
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
