package CAPS.CAPS_GPU_Server_Manage.auth.repository;

import java.time.Instant;
import java.util.Optional;

import CAPS.CAPS_GPU_Server_Manage.auth.domain.RefreshToken;

/** QueryDSL로 작성하는 리프레시 토큰 쿼리. 삭제 메서드는 삭제한 행 수를 반환한다. */
public interface RefreshTokenRepositoryCustom {

	/** 해시가 같고 아직 만료되지 않은 토큰 */
	Optional<RefreshToken> findValidByHash(String tokenHash, Instant now);

	/** 0이면 이미 다른 요청이 사용한 토큰이다. */
	long revoke(Long id);

	long revokeByHash(String tokenHash);

	long revokeAllOfUser(Long userId);

	/** keepId를 제외하고 사용자의 토큰을 모두 삭제한다. */
	long revokeOthersOfUser(Long userId, Long keepId);

	long purgeExpired(Instant now);
}
