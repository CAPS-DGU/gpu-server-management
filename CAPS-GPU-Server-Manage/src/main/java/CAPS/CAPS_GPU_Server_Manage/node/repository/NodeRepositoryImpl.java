package CAPS.CAPS_GPU_Server_Manage.node.repository;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.lab.domain.QLab.lab;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import lombok.RequiredArgsConstructor;

/**
 * 장비 목록과 장비별 활성 인스턴스 수. instance는 다른 도메인의 테이블이지만 읽기 전용 집계라 직접 조회한다.
 */
@RequiredArgsConstructor
public class NodeRepositoryImpl implements NodeRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public List<Node> findAllWithLab() {
		return queryFactory
				.selectFrom(node)
				.leftJoin(node.lab, lab).fetchJoin()
				.fetch();
	}

	@Override
	public Map<Long, Long> countActiveInstancesByNode() {
		NumberExpression<Long> count = instance.count();
		return queryFactory
				.select(gpu.node.id, count)
				.from(instance)
				.join(instance.gpu, gpu)
				.where(instance.status.in(InstanceStatus.ACTIVE))
				.groupBy(gpu.node.id)
				.fetch()
				.stream()
				.collect(Collectors.toMap(row -> row.get(gpu.node.id), row -> row.get(count)));
	}
}
