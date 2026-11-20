package CAPS.CAPS_GPU_Server_Manage.lab.repository;

import static CAPS.CAPS_GPU_Server_Manage.lab.domain.QLab.lab;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.querydsl.core.Tuple;
import com.querydsl.core.types.Predicate;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabResponse;
import lombok.RequiredArgsConstructor;

/**
 * 연구실 목록에 붙는 집계는 연구실 한 줄마다의 하위 쿼리로 읽는다(연구실 수만큼 쿼리가 나가지 않는다).
 * 읽기 전용 집계라 사용자 표와 장비 표를 여기서 바로 읽는다. 사용자와 장비를 고치는 일은 그 도메인의 Service가 맡는다.
 */
@RequiredArgsConstructor
public class LabRepositoryImpl implements LabRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public List<LabResponse> findAllWithStats() {
		return select(null);
	}

	@Override
	public Optional<LabResponse> findWithStats(Long labId) {
		return select(lab.id.eq(labId)).stream().findFirst();
	}

	/** 조건이 null이면 전체를 읽는다. */
	private List<LabResponse> select(Predicate condition) {
		List<Tuple> rows = queryFactory
				.select(lab.id, lab.name,
						// 그 연구실에 속한 사용자 수와 그들의 크레딧 잔액 합
						JPAExpressions.select(user.count()).from(user).where(user.lab.eq(lab)),
						JPAExpressions.select(user.creditBalance.sumBigDecimal()).from(user).where(user.lab.eq(lab)),
						// 그 연구실이 가진 장비 수
						JPAExpressions.select(node.count()).from(node).where(node.lab.eq(lab)))
				.from(lab)
				.where(condition)
				.orderBy(lab.id.asc())
				.fetch();
		return rows.stream()
				.map(row -> new LabResponse(row.get(lab.id), row.get(lab.name), row.get(2, Long.class),
						row.get(4, Long.class), row.get(3, BigDecimal.class)))
				.toList();
	}
}
