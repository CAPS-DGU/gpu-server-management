package CAPS.CAPS_GPU_Server_Manage.image.repository;

import static CAPS.CAPS_GPU_Server_Manage.image.domain.QImage.image;

import java.util.List;

import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/** 일괄 수정과 잠금은 영속성 컨텍스트를 거치지 않고 바로 DB에 나간다. 부르는 쪽(Service)의 트랜잭션 안에서 실행된다. */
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

	@Override
	public long clearDefault() {
		return queryFactory.update(image)
				.set(image.defaultImage, false)
				.where(image.defaultImage.isTrue())
				.execute();
	}

	/** 표 잠금은 QueryDSL로 쓸 수 없어 SQL로 보낸다. 표가 작고 관리자만 고치므로 표 하나를 통째로 잠근다 */
	@Override
	public void lockForChange() {
		entityManager.createNativeQuery("LOCK TABLE image IN SHARE ROW EXCLUSIVE MODE").executeUpdate();
	}
}
