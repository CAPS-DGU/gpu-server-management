package CAPS.CAPS_GPU_Server_Manage.credit.repository;

import static CAPS.CAPS_GPU_Server_Manage.credit.domain.QCreditTransaction.creditTransaction;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QGpu.gpu;
import static CAPS.CAPS_GPU_Server_Manage.node.domain.QNode.node;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.user.domain.QUser;
import lombok.RequiredArgsConstructor;

/** 조건은 지정된 것만 적용한다. null을 반환하는 조건은 QueryDSL이 건너뛴다. */
@RequiredArgsConstructor
public class CreditTransactionRepositoryImpl implements CreditTransactionRepositoryCustom {

	/** 부여나 조정을 처리한 관리자. 대상 사용자와 같은 테이블이라 별칭을 따로 둔다 */
	private static final QUser admin = new QUser("admin");

	private final JPAQueryFactory queryFactory;

	@Override
	public Page<CreditTransaction> findByUserId(Long userId, Pageable pageable) {
		BooleanExpression owned = creditTransaction.user.id.eq(userId);
		List<CreditTransaction> content = queryFactory
				.selectFrom(creditTransaction)
				.leftJoin(creditTransaction.instance, instance).fetchJoin()
				.where(owned)
				.orderBy(creditTransaction.createdAt.desc(), creditTransaction.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		Long total = queryFactory
				.select(creditTransaction.count())
				.from(creditTransaction)
				.where(owned)
				.fetchOne();
		return new PageImpl<>(content, pageable, total == null ? 0 : total);
	}

	@Override
	public Page<CreditTransaction> search(CreditSearchCondition condition, Pageable pageable) {
		BooleanExpression[] where = { matches(condition.q()), ofUser(condition.userId()), hasType(condition.type()),
				notBefore(condition.from()), before(condition.to()) };
		List<CreditTransaction> content = queryFactory
				.selectFrom(creditTransaction)
				.join(creditTransaction.user, user).fetchJoin()
				.leftJoin(creditTransaction.instance, instance).fetchJoin()
				.leftJoin(creditTransaction.createdBy, admin).fetchJoin()
				.where(where)
				.orderBy(creditTransaction.createdAt.desc(), creditTransaction.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		Long total = queryFactory
				.select(creditTransaction.count())
				.from(creditTransaction)
				.join(creditTransaction.user, user)
				.where(where)
				.fetchOne();
		return new PageImpl<>(content, pageable, total == null ? 0 : total);
	}

	/**
	 * credit 도메인의 Repository지만, 읽기만 하는 쿼리라 instance 테이블을 직접 조회한다.
	 * 과금은 실행을 시작한 때부터 끝난 때까지다. 그래서 상태가 아니라 두 시각을 조건으로 조회한다(실행 중인 것과, 실행 중에 종료가 요청된 것).
	 */
	@Override
	public List<Charging> findChargingByUserId(Long userId) {
		return queryFactory
				.select(Projections.constructor(Charging.class, instance.creditPerHour, instance.startedAt, node.id))
				.from(instance)
				.leftJoin(instance.gpu, gpu)
				.leftJoin(gpu.node, node)
				.where(instance.user.id.eq(userId), instance.startedAt.isNotNull(), instance.endedAt.isNull(),
						// 연구실이 내는 인스턴스는 사용자의 잔액과 혜택을 줄이지 않는다
						instance.paidLab.isNull())
				.fetch();
	}

	@Override
	public List<CAPS.CAPS_GPU_Server_Manage.credit.domain.LabCharging> findChargingByLabId(Long labId) {
		return queryFactory
				.select(instance.user.id, instance.creditPerHour, instance.startedAt, node.id)
				.from(instance)
				.leftJoin(instance.gpu, gpu)
				.leftJoin(gpu.node, node)
				.where(instance.paidLab.id.eq(labId), instance.startedAt.isNotNull(), instance.endedAt.isNull())
				.fetch()
				.stream()
				.map(row -> new CAPS.CAPS_GPU_Server_Manage.credit.domain.LabCharging(row.get(instance.user.id),
						new Charging(row.get(instance.creditPerHour), row.get(instance.startedAt), row.get(node.id))))
				.toList();
	}

	@Override
	public Page<CreditTransaction> findByLabId(Long labId, Long userId, Pageable pageable) {
		BooleanExpression[] where = { creditTransaction.lab.id.eq(labId), ofUser(userId) };
		List<CreditTransaction> content = queryFactory
				.selectFrom(creditTransaction)
				.join(creditTransaction.user, user).fetchJoin()
				.leftJoin(creditTransaction.instance, instance).fetchJoin()
				.where(where)
				.orderBy(creditTransaction.createdAt.desc(), creditTransaction.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		Long total = queryFactory
				.select(creditTransaction.count())
				.from(creditTransaction)
				.where(where)
				.fetchOne();
		return new PageImpl<>(content, pageable, total == null ? 0 : total);
	}

	/** 잔액이 바뀐 사용자의 학번이나 이름에 q가 포함된 항목. 사용자 목록의 검색과 같은 방식이다 */
	private BooleanExpression matches(String q) {
		if (q == null || q.isBlank()) {
			return null;
		}
		String word = q.strip();
		return user.studentNo.containsIgnoreCase(word).or(user.name.containsIgnoreCase(word));
	}

	private BooleanExpression ofUser(Long userId) {
		return userId == null ? null : creditTransaction.user.id.eq(userId);
	}

	private BooleanExpression hasType(CreditType type) {
		return type == null ? null : creditTransaction.type.eq(type);
	}

	private BooleanExpression notBefore(Instant from) {
		return from == null ? null : creditTransaction.createdAt.goe(from);
	}

	private BooleanExpression before(Instant to) {
		return to == null ? null : creditTransaction.createdAt.lt(to);
	}
}
