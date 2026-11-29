package CAPS.CAPS_GPU_Server_Manage.image.repository;

import static CAPS.CAPS_GPU_Server_Manage.image.domain.QImage.image;
import static CAPS.CAPS_GPU_Server_Manage.instance.domain.QInstance.instance;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class ImageRepositoryImpl implements ImageRepositoryCustom {

	private final JPAQueryFactory queryFactory;
	private final EntityManager entityManager;

	@Override
	public List<Image> findAllInListOrder(boolean enabledOnly) {
		return queryFactory
				.selectFrom(image)
				.where(enabledOnly ? image.enabled.isTrue() : null)
				.orderBy(image.defaultImage.desc(), image.name.asc(), image.id.asc())
				.fetch();
	}

	/** 일괄 수정 쿼리는 영속성 컨텍스트를 거치지 않고 DB에서 바로 실행된다. 호출하는 쪽(Service)의 트랜잭션 안에서 실행된다. */
	@Override
	public long clearDefault() {
		return queryFactory.update(image)
				.set(image.defaultImage, false)
				.where(image.defaultImage.isTrue())
				.execute();
	}

	/** instance는 다른 도메인의 테이블이지만 읽기 전용 집계라 직접 조회한다. */
	@Override
	public Map<Long, Long> countActiveInstancesByImage() {
		NumberExpression<Long> count = instance.count();
		return queryFactory
				.select(instance.image.id, count)
				.from(instance)
				.where(instance.status.in(InstanceStatus.ACTIVE))
				.groupBy(instance.image.id)
				.fetch()
				.stream()
				.collect(Collectors.toMap(row -> row.get(instance.image.id), row -> row.get(count)));
	}

	/**
	 * 테이블 잠금은 QueryDSL로 작성할 수 없어 SQL로 실행한다. 테이블이 작고 관리자만 수정하므로 테이블 전체를 잠근다.
	 * 영속성 컨텍스트를 거치지 않고 DB에서 바로 실행된다. 호출하는 쪽(Service)의 트랜잭션 안에서 실행된다.
	 */
	@Override
	public void lockForChange() {
		entityManager.createNativeQuery("LOCK TABLE image IN SHARE ROW EXCLUSIVE MODE").executeUpdate();
	}
}
