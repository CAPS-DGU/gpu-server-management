package CAPS.CAPS_GPU_Server_Manage.auth.repository;

import static CAPS.CAPS_GPU_Server_Manage.auth.domain.QRefreshToken.refreshToken;

import java.time.Instant;
import java.util.Optional;

import com.querydsl.jpa.impl.JPAQueryFactory;

import CAPS.CAPS_GPU_Server_Manage.auth.domain.RefreshToken;
import lombok.RequiredArgsConstructor;

/**
 * 일괄 삭제 쿼리는 영속성 컨텍스트를 거치지 않고 DB에서 바로 실행된다.
 * 호출하는 쪽(Service)의 트랜잭션 안에서 실행된다.
 */
@RequiredArgsConstructor
public class RefreshTokenRepositoryImpl implements RefreshTokenRepositoryCustom {

	private final JPAQueryFactory queryFactory;

	@Override
	public Optional<RefreshToken> findValidByHash(String tokenHash, Instant now) {
		return Optional.ofNullable(queryFactory
				.selectFrom(refreshToken)
				.where(refreshToken.tokenHash.eq(tokenHash), refreshToken.expiresAt.gt(now))
				.fetchOne());
	}

	@Override
	public long revoke(Long id) {
		return queryFactory.delete(refreshToken).where(refreshToken.id.eq(id)).execute();
	}

	@Override
	public long revokeByHash(String tokenHash) {
		return queryFactory.delete(refreshToken).where(refreshToken.tokenHash.eq(tokenHash)).execute();
	}

	@Override
	public long revokeAllOfUser(Long userId) {
		return queryFactory.delete(refreshToken).where(refreshToken.userId.eq(userId)).execute();
	}

	@Override
	public long revokeOthersOfUser(Long userId, Long keepId) {
		return queryFactory.delete(refreshToken)
				.where(refreshToken.userId.eq(userId), refreshToken.id.ne(keepId))
				.execute();
	}

	@Override
	public long purgeExpired(Instant now) {
		return queryFactory.delete(refreshToken).where(refreshToken.expiresAt.lt(now)).execute();
	}
}
