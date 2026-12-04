package CAPS.CAPS_GPU_Server_Manage.instance.repository;

import static CAPS.CAPS_GPU_Server_Manage.image.domain.QImage.image;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;
import static CAPS.CAPS_GPU_Server_Manage.storage.domain.QHomeVolume.homeVolume;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceScope;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSearchCondition;
import lombok.RequiredArgsConstructor;

/** 조건은 지정된 것만 적용한다. null을 반환하는 조건은 QueryDSL이 건너뛴다. */
@RequiredArgsConstructor
public class InstanceRepositoryImpl implements InstanceRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public long countActiveByUserId(Long userId, java.time.Instant lostBefore) {
		Long count = queryFactory
				.select(instance.count())
				.from(instance)
				.leftJoin(instance.gpu, gpu)
				.leftJoin(gpu.node, node)
				.where(instance.user.id.eq(userId), instance.status.in(InstanceStatus.ACTIVE),
						// 서버의 보고가 lostBefore 전에 끊긴 인스턴스(연락 끊김)는 세지 않는다
						node.id.isNull().or(node.lastHeartbeatAt.isNull()).or(node.lastHeartbeatAt.goe(lostBefore)))
				.fetchOne();
		return count == null ? 0 : count;
	}

	@Override
	public boolean existsActiveBySshUsername(String sshUsername) {
		return queryFactory
				.select(instance.id)
				.from(instance)
				.where(instance.sshUsername.eq(sshUsername), instance.status.in(InstanceStatus.ACTIVE))
				.fetchFirst() != null;
	}

	@Override
	public Page<Instance> findOwned(Long userId, InstanceScope scope, Pageable pageable) {
		BooleanExpression[] where = { instance.user.id.eq(userId), inScope(userId, scope) };
		List<Instance> content = queryFactory
				.selectFrom(instance)
				.join(instance.tier, tier).fetchJoin()
				.where(where)
				.orderBy(instance.createdAt.desc(), instance.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		Long total = queryFactory
				.select(instance.count())
				.from(instance)
				.where(where)
				.fetchOne();
		return new PageImpl<>(content, pageable, total == null ? 0 : total);
	}

	private BooleanExpression inScope(Long userId, InstanceScope scope) {
		BooleanExpression active = instance.status.in(InstanceStatus.ACTIVE);
		return switch (scope) {
			case ACTIVE -> active;
			case ALL -> null;
			case LATEST -> active.or(latestEnded(userId));
		};
	}

	/**
	 * 접속 이름마다 가장 최근에 끝난 인스턴스 하나(끝난 인스턴스 중 id가 가장 큰 것).
	 * 같은 접속 이름의 활성 인스턴스가 있으면 뺀다. 그 이름으로는 활성 인스턴스가 이미 목록에 나오기 때문이다.
	 * 홈을 지운 이름도 뺀다.
	 */
	private BooleanExpression latestEnded(Long userId) {
		QInstance ended = new QInstance("ended");
		QInstance alive = new QInstance("alive");
		return instance.id.in(JPAExpressions
				.select(ended.id.max())
				.from(ended)
				.where(ended.user.id.eq(userId), ended.status.notIn(InstanceStatus.ACTIVE))
				.groupBy(ended.sshUsername))
				.and(JPAExpressions
						.selectOne()
						.from(alive)
						.where(alive.user.id.eq(userId), alive.sshUsername.eq(instance.sshUsername),
								alive.status.in(InstanceStatus.ACTIVE))
						.notExists())
				// 홈을 지웠거나 지우는 중인 이름은 뺀다: 사용자가 지운 인스턴스다(기록은 scope=all에 남는다)
				.and(JPAExpressions
						.selectOne()
						.from(homeVolume)
						.where(homeVolume.sshUsername.eq(instance.sshUsername),
								homeVolume.deletedAt.isNotNull().or(homeVolume.deleteRequestedAt.isNotNull()))
						.notExists());
	}

	@Override
	public Optional<Instance> findDetailById(Long instanceId) {
		return Optional.ofNullable(queryFactory
				.selectFrom(instance)
				.join(instance.user, user).fetchJoin()
				.join(instance.tier, tier).fetchJoin()
				.join(instance.image, image).fetchJoin()
				.where(instance.id.eq(instanceId))
				.fetchOne());
	}

	@Override
	public Page<Instance> search(InstanceSearchCondition condition, Pageable pageable) {
		BooleanExpression[] where = { ownedBy(condition.userId()), ofTier(condition.tierId()),
				onNode(condition.nodeId()), hasStatus(condition.statuses()) };
		List<Instance> content = queryFactory
				.selectFrom(instance)
				.join(instance.user, user).fetchJoin()
				.join(instance.tier, tier).fetchJoin()
				.leftJoin(instance.gpu, gpu).fetchJoin()
				.leftJoin(gpu.node, node).fetchJoin()
				.where(where)
				.orderBy(instance.createdAt.desc(), instance.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		Long total = queryFactory
				.select(instance.count())
				.from(instance)
				.leftJoin(instance.gpu, gpu)
				.where(where)
				.fetchOne();
		return new PageImpl<>(content, pageable, total == null ? 0 : total);
	}

	private BooleanExpression ownedBy(Long userId) {
		return userId == null ? null : instance.user.id.eq(userId);
	}

	private BooleanExpression ofTier(Long tierId) {
		return tierId == null ? null : instance.tier.id.eq(tierId);
	}

	/** nodeId 장비의 카드에 배치된 인스턴스. 아직 배치되지 않은 인스턴스는 어느 장비로 조회해도 나오지 않는다 */
	private BooleanExpression onNode(Long nodeId) {
		return nodeId == null ? null : gpu.node.id.eq(nodeId);
	}

	private BooleanExpression hasStatus(List<InstanceStatus> statuses) {
		return statuses == null || statuses.isEmpty() ? null : instance.status.in(statuses);
	}

	@Override
	public List<Long> findUnansweredIds(Instant createdBefore) {
		return queryFactory
				.select(instance.id)
				.from(instance)
				.where(instance.gpu.isNull(),
						instance.status.in(InstanceStatus.REQUESTED, InstanceStatus.STOPPING),
						instance.createdAt.lt(createdBefore))
				.orderBy(instance.id.asc())
				.fetch();
	}

	@Override
	public List<Instance> findForRunner(Long nodeId, Collection<Long> tierIds) {
		// gpu는 아래의 leftJoin 별칭이다. 배치 전(gpu가 없는) 인스턴스도 결과에 남는다
		BooleanExpression onNode = gpu.node.id.eq(nodeId);
		BooleanExpression waiting = tierIds.isEmpty() ? null
				: instance.gpu.isNull().and(instance.status.eq(InstanceStatus.REQUESTED)).and(instance.tier.id.in(tierIds));
		return queryFactory
				.selectFrom(instance)
				.join(instance.user, user).fetchJoin()
				.join(instance.tier, tier).fetchJoin()
				.leftJoin(instance.gpu, gpu).fetchJoin()
				.leftJoin(gpu.node, node).fetchJoin()
				.where(instance.status.in(InstanceStatus.ACTIVE), waiting == null ? onNode : onNode.or(waiting))
				.orderBy(instance.id.asc())
				.fetch();
	}

	@Override
	public long countActiveOnCardWithComputeLimit(Long gpuId, Long tierId, int computeLimitPct) {
		Long count = queryFactory
				.select(instance.count())
				.from(instance)
				.where(instance.gpu.id.eq(gpuId), instance.tier.id.eq(tierId),
						instance.computeLimitPct.eq(computeLimitPct), instance.status.in(InstanceStatus.ACTIVE))
				.fetchOne();
		return count == null ? 0 : count;
	}

	@Override
	public List<Instance> findRunningWithTunnel() {
		return queryFactory
				.selectFrom(instance)
				.join(instance.user, user).fetchJoin()
				.where(instance.status.eq(InstanceStatus.RUNNING), instance.tunnelPort.isNotNull())
				.orderBy(instance.id.asc())
				.fetch();
	}

	@Override
	public boolean existsActiveByTunnelPort(int tunnelPort) {
		return queryFactory
				.select(instance.id)
				.from(instance)
				.where(instance.tunnelPort.eq(tunnelPort), instance.status.in(InstanceStatus.ACTIVE))
				.fetchFirst() != null;
	}

	@Override
	public boolean existsActiveByNotebookTunnelPort(int notebookTunnelPort) {
		return queryFactory
				.select(instance.id)
				.from(instance)
				.where(instance.notebookTunnelPort.eq(notebookTunnelPort), instance.status.in(InstanceStatus.ACTIVE))
				.fetchFirst() != null;
	}
}
