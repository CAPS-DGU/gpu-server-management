package CAPS.CAPS_GPU_Server_Manage.report.repository;

import static CAPS.CAPS_GPU_Server_Manage.event.domain.QEvent.event;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpuModel.gpuModel;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;
import static CAPS.CAPS_GPU_Server_Manage.roster.domain.QRoster.roster;
import static CAPS.CAPS_GPU_Server_Manage.roster.domain.QRosterEntry.rosterEntry;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Repository;

import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.QLab;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.roster.domain.RosterEntry;
import lombok.RequiredArgsConstructor;

/** 사용 보고서용 읽기 전용 조회. 여러 도메인의 테이블을 읽기만 한다. */
@Repository
@RequiredArgsConstructor
public class UsageReportQuery {

	private final JPAQueryFactory queryFactory;

	/**
	 * 시작했고, 기간 끝 전에 시작해 기간 시작 뒤에 끝났거나 아직 끝나지 않은 인스턴스. 주인, 소속, 티어, 카드, 장비, 장비의 연구실을 함께 읽는다.
	 * userId가 있으면 그 사용자의 것만.
	 */
	public List<Instance> instancesOverlapping(Instant start, Instant end, Long userId) {
		QLab userLab = new QLab("userLab");
		QLab nodeLab = new QLab("nodeLab");
		return queryFactory
				.selectFrom(instance)
				.join(instance.user, user).fetchJoin()
				.leftJoin(user.lab, userLab).fetchJoin()
				.join(instance.tier, tier).fetchJoin()
				.leftJoin(instance.gpu, gpu).fetchJoin()
				.leftJoin(gpu.model, gpuModel).fetchJoin()
				.leftJoin(gpu.node, node).fetchJoin()
				.leftJoin(node.lab, nodeLab).fetchJoin()
				.where(instance.startedAt.isNotNull(), instance.startedAt.lt(end),
						instance.endedAt.isNull().or(instance.endedAt.gt(start)),
						userId == null ? null : instance.user.id.eq(userId))
				.orderBy(instance.id.asc())
				.fetch();
	}

	/** 계정을 승인한 가입 명단(반). 한 계정은 명단 항목 하나로만 승인된다. */
	public List<RosterEntry> rosterEntriesOf(Collection<Long> userIds) {
		if (userIds.isEmpty()) {
			return List.of();
		}
		return queryFactory
				.selectFrom(rosterEntry)
				.join(rosterEntry.roster, roster).fetchJoin()
				.where(rosterEntry.usedBy.id.in(userIds))
				.fetch();
	}

	/** 자리를 내주고 있는(운영 중, 비우는 중) 장비의 카드. */
	public List<Gpu> offeringGpus() {
		QLab nodeLab = new QLab("nodeLab");
		return queryFactory
				.selectFrom(gpu)
				.join(gpu.node, node).fetchJoin()
				.leftJoin(node.lab, nodeLab).fetchJoin()
				.join(gpu.model, gpuModel).fetchJoin()
				.where(node.status.in(NodeStatus.ACTIVE, NodeStatus.DRAINING))
				.orderBy(node.name.asc(), gpu.deviceIndex.asc())
				.fetch();
	}

	/** 장비의 보고 끊김과 재개 이벤트, 오래된 것부터. */
	public List<Event> nodeOnlineEvents(Collection<Long> nodeIds, Instant end) {
		if (nodeIds.isEmpty()) {
			return List.of();
		}
		return queryFactory
				.selectFrom(event)
				.where(event.node.id.in(nodeIds), event.type.in(EventType.NODE_OFFLINE, EventType.NODE_ONLINE),
						event.createdAt.lt(end))
				.orderBy(event.createdAt.asc(), event.id.asc())
				.fetch();
	}

	/** 기간에 요청했지만 빈 자리가 없어 거절된 인스턴스 수, 티어별. tier.id, tier.name, count. */
	public List<Tuple> notStartedByTier(Instant start, Instant end) {
		return queryFactory
				.select(tier.id, tier.name, instance.count())
				.from(instance)
				.join(instance.tier, tier)
				.where(instance.status.eq(InstanceStatus.REJECTED), instance.createdAt.goe(start), instance.createdAt.lt(end))
				.groupBy(tier.id, tier.name)
				.orderBy(tier.name.asc())
				.fetch();
	}
}
