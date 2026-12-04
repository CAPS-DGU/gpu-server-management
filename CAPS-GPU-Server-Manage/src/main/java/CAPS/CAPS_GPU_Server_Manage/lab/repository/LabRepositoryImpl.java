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
 * 연구실 목록의 집계(구성원 수, 구성원의 정산된 잔액 합, 장비 수)는 목록 쿼리 안의 서브쿼리로 함께 조회한다.
 * 연구실 수만큼 쿼리를 따로 실행하지 않는다.
 * 읽기 전용 집계라 사용자 테이블과 장비 테이블을 여기서 직접 조회한다. 사용자와 장비를 수정하는 작업은 각 도메인의 Service가 담당한다.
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

	/** 조건이 null이면 전체를 조회한다. */
	private List<LabResponse> select(Predicate condition) {
		List<Tuple> rows = queryFactory
				.select(lab.id, lab.name, lab.weeklyCredits,
						// 각 연구실에 속한 사용자의 수와 정산된 잔액 합
						JPAExpressions.select(user.count()).from(user).where(user.lab.eq(lab)),
						JPAExpressions.select(user.creditBalance.sumBigDecimal()).from(user).where(user.lab.eq(lab)),
						// 각 연구실의 장비 수
						JPAExpressions.select(node.count()).from(node).where(node.lab.eq(lab)))
				.from(lab)
				.where(condition)
				.orderBy(lab.id.asc())
				.fetch();
		return rows.stream()
				// 이번 주에 쓴 양과 책임자는 LabService가 채운다
				.map(row -> new LabResponse(row.get(lab.id), row.get(lab.name), row.get(3, Long.class),
						row.get(5, Long.class), row.get(4, BigDecimal.class), row.get(lab.weeklyCredits), null, null))
				.toList();
	}
}
