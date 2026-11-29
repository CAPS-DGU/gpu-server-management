package CAPS.CAPS_GPU_Server_Manage.user.repository;

import static CAPS.CAPS_GPU_Server_Manage.user.domain.QSshKey.sshKey;

import com.querydsl.jpa.impl.JPAQueryFactory;

import lombok.RequiredArgsConstructor;

/** 삭제 쿼리는 영속성 컨텍스트를 거치지 않고 DB에서 바로 실행된다. 호출하는 쪽(Service)의 트랜잭션 안에서 실행된다. */
@RequiredArgsConstructor
public class SshKeyRepositoryImpl implements SshKeyRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public long deleteOwned(Long userId, Long keyId) {
		return queryFactory.delete(sshKey)
				.where(sshKey.id.eq(keyId), sshKey.userId.eq(userId))
				.execute();
	}
}
