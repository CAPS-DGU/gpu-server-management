package CAPS.CAPS_GPU_Server_Manage.event.repository;

import static CAPS.CAPS_GPU_Server_Manage.event.domain.QEvent.event;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.domain.QEvent;
import CAPS.CAPS_GPU_Server_Manage.event.domain.Severity;
import CAPS.CAPS_GPU_Server_Manage.event.dto.EventSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import lombok.RequiredArgsConstructor;

/** 조건은 지정된 것만 적용한다. null을 반환하는 조건은 QueryDSL이 건너뛴다. */
@RequiredArgsConstructor
public class EventRepositoryImpl implements EventRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public Page<Event> search(EventSearchCondition condition, Pageable pageable) {
		BooleanExpression[] where = { hasType(condition.types()), hasSeverity(condition.severity()),
				onNode(condition.nodeId()), ofInstance(condition.instanceId()) };
		List<Event> content = queryFactory
				.selectFrom(event)
				.leftJoin(event.node, node).fetchJoin()
				.leftJoin(event.instance, instance).fetchJoin()
				.leftJoin(event.user, user).fetchJoin()
				.where(where)
				.orderBy(event.createdAt.desc(), event.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		Long total = queryFactory
				.select(event.count())
				.from(event)
				.where(where)
				.fetchOne();
		return new PageImpl<>(content, pageable, total == null ? 0 : total);
	}

	@Override
	public Page<Event> findNotifications(Long userId, Instant after, Pageable pageable) {
		List<Event> content = queryFactory
				.selectFrom(event)
				.leftJoin(event.instance, instance).fetchJoin()
				.where(event.user.id.eq(userId), createdAfter(after))
				.orderBy(event.createdAt.desc(), event.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		return new PageImpl<>(content, pageable, countNotifications(userId, after));
	}

	@Override
	public long countNotifications(Long userId, Instant after) {
		Long count = queryFactory
				.select(event.count())
				.from(event)
				.where(event.user.id.eq(userId), createdAfter(after))
				.fetchOne();
		return count == null ? 0 : count;
	}

	/** 읽기 전용이라 users를 여기서 직접 조회한다. 읽은 시각은 user 도메인의 Service가 기록한다. */
	@Override
	public Instant findNotificationsReadAt(Long userId) {
		return queryFactory
				.select(user.notificationsReadAt)
				.from(user)
				.where(user.id.eq(userId))
				.fetchOne();
	}

	@Override
	public List<Node> findWatchedNodes() {
		return queryFactory
				.selectFrom(node)
				.where(node.status.in(NodeStatus.READY, NodeStatus.ACTIVE, NodeStatus.DRAINING))
				.orderBy(node.id.asc())
				.fetch();
	}

	/** 장비마다 보고 끊김과 재개 이벤트 중 id가 가장 큰 것(가장 나중에 남긴 것)의 종류를 조회한다. */
	@Override
	public Map<Long, EventType> findLatestHeartbeatEventTypes() {
		QEvent latest = new QEvent("latest");
		return queryFactory
				.select(event.node.id, event.type)
				.from(event)
				.where(event.id.in(JPAExpressions
						.select(latest.id.max())
						.from(latest)
						.where(latest.node.isNotNull(),
								latest.type.in(EventType.NODE_OFFLINE, EventType.NODE_ONLINE))
						.groupBy(latest.node.id)))
				.fetch()
				.stream()
				.collect(Collectors.toMap(row -> row.get(event.node.id), row -> row.get(event.type)));
	}

	/** 과금은 실행을 시작한 때부터 끝난 때까지다. 크레딧의 추정 잔액 계산과 같은 조건으로 조회한다. */
	@Override
	public List<ChargingUser> findCharging() {
		return queryFactory
				.select(user, instance.creditPerHour, instance.startedAt, node.id)
				.from(instance)
				.join(instance.user, user)
				.leftJoin(instance.gpu, gpu)
				.leftJoin(gpu.node, node)
				// 연구실이 내는 인스턴스는 사용자의 크레딧을 줄이지 않는다(연구실 크레딧은 LabCreditLowJob이 확인한다)
				.where(instance.startedAt.isNotNull(), instance.endedAt.isNull(), instance.paidLab.isNull())
				.fetch()
				.stream()
				.map(row -> new ChargingUser(row.get(user),
						new Charging(row.get(instance.creditPerHour), row.get(instance.startedAt), row.get(node.id))))
				.toList();
	}

	@Override
	public Set<Long> findUserIdsNotifiedAfter(EventType type, Instant after, Collection<Long> userIds) {
		if (userIds.isEmpty()) {
			return Set.of();
		}
		return new HashSet<>(queryFactory
				.select(event.user.id)
				.from(event)
				.where(event.user.id.in(userIds), event.type.eq(type), event.createdAt.gt(after))
				.fetch());
	}

	private BooleanExpression createdAfter(Instant after) {
		return after == null ? null : event.createdAt.gt(after);
	}

	private BooleanExpression hasType(List<EventType> types) {
		return types == null || types.isEmpty() ? null : event.type.in(types);
	}

	private BooleanExpression hasSeverity(Severity severity) {
		return severity == null ? null : event.severity.eq(severity);
	}

	private BooleanExpression onNode(Long nodeId) {
		return nodeId == null ? null : event.node.id.eq(nodeId);
	}

	private BooleanExpression ofInstance(Long instanceId) {
		return instanceId == null ? null : event.instance.id.eq(instanceId);
	}
}
