package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.tier.domain.QTier.tier;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import com.querydsl.core.Tuple;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse.Occupant;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierKind;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/**
 * 카드에 배치된 활성 인스턴스. instance, users는 다른 도메인의 테이블이지만 배치 판정을 위한 읽기 전용 조회라 직접 조회한다.
 * 쿼리는 카드 수나 인스턴스 수에 따라 늘지 않는다(두 개).
 */
@Repository
@RequiredArgsConstructor
public class PlacementRepository {

	private final JPAQueryFactory queryFactory;
	private final EntityManager entityManager;

	/** 카드 id별 활성 인스턴스(인스턴스 id순). 여러 카드를 쓰는 인스턴스는 그 카드마다 나온다 */
	public Map<Long, List<Occupant>> findOccupantsByGpu() {
		List<Tuple> rows = queryFactory
				.select(instance.id, instance.gpu.id, instance.name, instance.sshUsername, instance.status,
						instance.vramLimitMib, instance.computeLimitPct, user.id, user.studentNo, user.name, tier.id,
						tier.name, tier.color, tier.kind, tier.cardCount)
				.from(instance)
				.join(instance.user, user)
				.join(instance.tier, tier)
				.where(instance.gpu.isNotNull(), instance.status.in(InstanceStatus.ACTIVE))
				.orderBy(instance.id.asc())
				.fetch();
		Map<Long, List<Long>> extras = new HashMap<>();
		entityManager.createQuery("select i.id, e from Instance i join i.extraGpuIds e where i.status in :active",
				Object[].class)
				.setParameter("active", InstanceStatus.ACTIVE)
				.getResultList()
				.forEach(row -> extras.computeIfAbsent((Long) row[0], id -> new ArrayList<>()).add((Long) row[1]));
		Map<Long, List<Occupant>> byGpu = new HashMap<>();
		for (Tuple row : rows) {
			boolean whole = row.get(tier.kind) == TierKind.WHOLE;
			Integer limit = row.get(instance.vramLimitMib);
			Occupant occupant = new Occupant(row.get(instance.id), row.get(instance.name), row.get(instance.sshUsername),
					row.get(instance.status), row.get(user.id), row.get(user.studentNo), row.get(user.name),
					row.get(tier.id), row.get(tier.name), row.get(tier.color), whole,
					whole ? row.get(tier.cardCount) : 1, limit == null ? 0 : limit, row.get(instance.computeLimitPct));
			byGpu.computeIfAbsent(row.get(instance.gpu.id), id -> new ArrayList<>()).add(occupant);
			for (Long extra : extras.getOrDefault(row.get(instance.id), List.of())) {
				byGpu.computeIfAbsent(extra, id -> new ArrayList<>()).add(occupant);
			}
		}
		return byGpu;
	}
}
