package CAPS.CAPS_GPU_Server_Manage.user.repository;

import static CAPS.CAPS_GPU_Server_Manage.event.domain.QEvent.event;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;
import static CAPS.CAPS_GPU_Server_Manage.lab.domain.QLab.lab;
import static CAPS.CAPS_GPU_Server_Manage.user.domain.QUser.user;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSearchCondition;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/** 조건은 준 것만 건다. null을 돌려주는 조건은 QueryDSL이 건너뛴다. */
@RequiredArgsConstructor
public class UserRepositoryImpl implements UserRepositoryCustom {

	private final JPAQueryFactory queryFactory;
	private final EntityManager entityManager;

	@Override
	public Page<User> search(UserSearchCondition condition, Pageable pageable) {
		BooleanExpression[] where = { matches(condition.q()), hasRole(condition.role()), inLab(condition.labId()),
				hasStatus(condition.status()) };
		// 승인 대기 계정을 맨 위로 올린다
		NumberExpression<Integer> pendingFirst = new CaseBuilder()
				.when(user.status.eq(UserStatus.PENDING)).then(0)
				.otherwise(1);

		List<User> content = queryFactory
				.selectFrom(user)
				.leftJoin(user.lab, lab).fetchJoin()
				.where(where)
				.orderBy(pendingFirst.asc(), user.createdAt.desc(), user.id.desc())
				.offset(pageable.getOffset())
				.limit(pageable.getPageSize())
				.fetch();
		Long total = queryFactory
				.select(user.count())
				.from(user)
				.where(where)
				.fetchOne();
		return new PageImpl<>(content, pageable, total == null ? 0 : total);
	}

	/** 읽기 전용 집계라 instance를 여기서 바로 읽는다. */
	@Override
	public Map<Long, Long> countActiveInstancesByUser(Collection<Long> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		NumberExpression<Long> count = instance.count();
		return queryFactory
				.select(instance.user.id, count)
				.from(instance)
				.where(instance.user.id.in(userIds), instance.status.in(InstanceStatus.ACTIVE))
				.groupBy(instance.user.id)
				.fetch()
				.stream()
				.collect(Collectors.toMap(row -> row.get(instance.user.id), row -> row.get(count)));
	}

	/** 읽기 전용 집계라 event를 여기서 바로 읽는다. 알림은 이벤트 가운데 대상 사용자가 그 사용자인 줄이다. */
	@Override
	public long countNotificationsAfter(Long userId, Instant after) {
		Long count = queryFactory
				.select(event.count())
				.from(event)
				.where(event.user.id.eq(userId), after == null ? null : event.createdAt.gt(after))
				.fetchOne();
		return count == null ? 0 : count;
	}

	@Override
	public void reload(User user) {
		entityManager.refresh(user);
	}

	/** 학번이나 이름에 그 글자가 들어 있는 계정. 대소문자는 가리지 않고, %와 _도 글자 그대로 찾는다. */
	private BooleanExpression matches(String q) {
		if (q == null || q.isBlank()) {
			return null;
		}
		String word = q.strip();
		return user.studentNo.containsIgnoreCase(word).or(user.name.containsIgnoreCase(word));
	}

	private BooleanExpression hasRole(Role role) {
		return role == null ? null : user.role.eq(role);
	}

	private BooleanExpression inLab(Long labId) {
		return labId == null ? null : user.lab.id.eq(labId);
	}

	private BooleanExpression hasStatus(UserStatus status) {
		return status == null ? null : user.status.eq(status);
	}
}
