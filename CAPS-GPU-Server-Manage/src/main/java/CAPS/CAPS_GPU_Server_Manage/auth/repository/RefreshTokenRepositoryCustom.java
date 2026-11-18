package CAPS.CAPS_GPU_Server_Manage.auth.repository;

import java.time.Instant;
import java.util.Optional;

import CAPS.CAPS_GPU_Server_Manage.auth.domain.RefreshToken;

/** QueryDSL로 쓰는 리프레시 토큰 쿼리. 삭제는 지운 행 수를 돌려준다. */
public interface RefreshTokenRepositoryCustom {

	/** 해시가 같고 아직 만료되지 않은 토큰 */
	Optional<RefreshToken> findValidByHash(String tokenHash, Instant now);

	/** 0이면 이미 다른 요청이 쓴 토큰이다. */
	long revoke(Long id);

	long revokeByHash(String tokenHash);

	long revokeAllOfUser(Long userId);

	/** keepId를 뺀 그 사용자의 토큰을 모두 지운다. */
	long revokeOthersOfUser(Long userId, Long keepId);

	long purgeExpired(Instant now);
}
