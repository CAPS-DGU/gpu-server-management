package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import CAPS.CAPS_GPU_Server_Manage.auth.dto.IssuedRefreshToken;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginSession;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;

/**
 * 로그인 세션을 Redis에 저장한다. 리프레시 토큰의 발급과 교체, 세션 삭제, 액세스 토큰이 속한 세션의 확인을 담당한다.
 * 세션을 삭제하면 리프레시 토큰뿐 아니라 그 세션에서 발급한 액세스 토큰도 만료 전에 바로 무효가 된다.
 * 키는 세 종류이고, 마지막 로그인이나 재발급 뒤로 리프레시 토큰의 유효 시간(app.jwt.refresh-ttl)이 지나면 Redis가 삭제한다.
 * - auth:session:{세션 id}: 사용자 id와 현재 리프레시 토큰의 해시
 * - auth:refresh:{토큰 해시}: 세션 id. 리프레시 토큰의 원문은 저장하지 않고 SHA-256 해시만 저장한다
 * - auth:user-sessions:{사용자 id}: 사용자의 세션 id 목록. 계정의 로그인 세션을 한꺼번에 삭제할 때 사용한다
 */
@Service
@RequiredArgsConstructor
public class LoginSessionService {

	/** 리프레시 토큰의 길이(바이트). 무작위 256비트다 */
	private static final int TOKEN_BYTES = 32;
	/** 세션 id는 비밀 값이 아니다. JSON 숫자로 정확히 표현되는 53비트 범위에서 만든다 */
	private static final long SESSION_ID_MASK = (1L << 53) - 1;

	private static final String SESSION = "auth:session:";
	private static final String REFRESH = "auth:refresh:";
	private static final String USER_SESSIONS = "auth:user-sessions:";
	/** 방금 바꾼 리프레시 토큰의 해시 → 세션 id. app.auth.refresh-reuse-window 동안 한 번만 쓴다 */
	private static final String RECENT = "auth:refresh-recent:";
	private static final String FIELD_USER = "userId";
	private static final String FIELD_REFRESH = "refresh";

	private final StringRedisTemplate redis;
	private final AppProperties appProperties;
	private final SecureRandom secureRandom = new SecureRandom();

	/** 로그인할 때 세션을 만들고 첫 리프레시 토큰을 발급한다. */
	public IssuedRefreshToken issue(Long userId) {
		String sessionId = Long.toString(secureRandom.nextLong() & SESSION_ID_MASK);
		String rawToken = newToken();
		String hash = sha256(rawToken);
		Duration ttl = ttl();
		String userSessions = USER_SESSIONS + userId;

		redis.opsForHash().putAll(SESSION + sessionId, Map.of(FIELD_USER, userId.toString(), FIELD_REFRESH, hash));
		redis.expire(SESSION + sessionId, ttl);
		redis.opsForValue().set(REFRESH + hash, sessionId, ttl);
		pruneExpired(userSessions);
		redis.opsForSet().add(userSessions, sessionId);
		redis.expire(userSessions, ttl);
		return new IssuedRefreshToken(Long.valueOf(sessionId), rawToken);
	}

	/** 쿠키로 받은 리프레시 토큰이 속한, 아직 유효한 세션 */
	public Optional<LoginSession> find(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			return Optional.empty();
		}
		String hash = sha256(rawToken);
		String sessionId = redis.opsForValue().get(REFRESH + hash);
		Duration reuse = appProperties.auth().refreshReuseWindow();
		if (sessionId == null && reuse != null && !reuse.isZero() && !reuse.isNegative()) {
			// 방금 바꾼 토큰(재사용 허용 시간 안). 실제로 받을지는 rotate가 한 번만 정한다
			sessionId = redis.opsForValue().get(RECENT + hash);
		}
		return sessionId == null ? Optional.empty() : load(sessionId);
	}

	/**
	 * 리프레시 토큰을 새 값으로 교체한다. 세션 id는 바뀌지 않는다.
	 * 사용한 토큰은 조회와 동시에 삭제하므로(GETDEL), 같은 토큰으로 동시에 들어온 요청은 하나만 통과한다.
	 * app.auth.refresh-reuse-window가 0보다 크면 바꾼 토큰을 그 시간 동안 한 번 더 받아 새 토큰을 준다(응답 유실 대비).
	 */
	public IssuedRefreshToken rotate(String rawToken) {
		String usedHash = rawToken == null || rawToken.isBlank() ? null : sha256(rawToken);
		String sessionId = usedHash == null ? null : redis.opsForValue().getAndDelete(REFRESH + usedHash);
		Duration reuse = appProperties.auth().refreshReuseWindow();
		boolean reuseWindow = reuse != null && !reuse.isZero() && !reuse.isNegative();
		if (sessionId != null && reuseWindow) {
			// 이 응답이 사라져도 같은 토큰으로 한 번 더 바꿀 수 있게 잠시 기억한다
			redis.opsForValue().set(RECENT + usedHash, sessionId, reuse);
		} else if (sessionId == null && usedHash != null && reuseWindow) {
			// 방금 바꾼 토큰이 다시 왔다: 응답이 사라졌거나 다른 탭이 먼저 바꿨다. 한 번만 받는다
			sessionId = redis.opsForValue().getAndDelete(RECENT + usedHash);
		}
		LoginSession session = sessionId == null ? null : load(sessionId).orElse(null);
		if (session == null) {
			throw new ApiException(ErrorCode.TOKEN_INVALID);
		}
		String nextToken = newToken();
		String hash = sha256(nextToken);
		Duration ttl = ttl();
		redis.opsForValue().set(REFRESH + hash, sessionId, ttl);
		// 위에서 세션을 확인한 뒤에 세션이 삭제됐다면 아래 put이 세션 키를 다시 만든다.
		// 다시 만들어진 키에는 사용자 id가 없으므로 유효한 세션으로 인정되지 않는다
		redis.opsForHash().put(SESSION + sessionId, FIELD_REFRESH, hash);
		redis.expire(SESSION + sessionId, ttl);
		redis.expire(USER_SESSIONS + session.userId(), ttl);
		return new IssuedRefreshToken(session.id(), nextToken);
	}

	/** 리프레시 토큰이 속한 세션을 삭제한다(로그아웃). 토큰이 없거나 유효하지 않으면 아무것도 하지 않는다. */
	public void revoke(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			return;
		}
		String sessionId = redis.opsForValue().getAndDelete(REFRESH + sha256(rawToken));
		if (sessionId != null) {
			remove(sessionId);
		}
	}

	/** userId의 세션 중 keepSessionId를 제외하고 모두 삭제한다. keepSessionId가 null이면 전부 삭제한다. */
	public void revokeOthers(Long userId, Long keepSessionId) {
		Set<String> sessionIds = redis.opsForSet().members(USER_SESSIONS + userId);
		if (sessionIds == null) {
			return;
		}
		String keep = keepSessionId == null ? null : keepSessionId.toString();
		for (String sessionId : sessionIds) {
			if (!sessionId.equals(keep)) {
				remove(sessionId);
			}
		}
	}

	/** 액세스 토큰이 속한 세션이 유효한지 확인한다. 삭제됐거나(로그아웃, 비밀번호 변경, 관리자 조치) 만료된 세션이면 false를 반환한다. */
	public boolean isActive(Long sessionId, Long userId) {
		if (sessionId == null || userId == null) {
			return false;
		}
		return userId.toString().equals(redis.opsForHash().get(SESSION + sessionId, FIELD_USER));
	}

	private Optional<LoginSession> load(String sessionId) {
		Object userId = redis.opsForHash().get(SESSION + sessionId, FIELD_USER);
		return userId == null ? Optional.empty()
				: Optional.of(new LoginSession(Long.valueOf(sessionId), Long.valueOf(userId.toString())));
	}

	private void remove(String sessionId) {
		Map<Object, Object> session = redis.opsForHash().entries(SESSION + sessionId);
		Object hash = session.get(FIELD_REFRESH);
		if (hash != null) {
			redis.delete(REFRESH + hash);
		}
		redis.delete(SESSION + sessionId);
		Object userId = session.get(FIELD_USER);
		if (userId != null) {
			redis.opsForSet().remove(USER_SESSIONS + userId, sessionId);
		}
	}

	/** 유효 시간이 지나 사라진 세션의 id를 목록에서 정리한다. 로그인할 때마다 호출한다. */
	private void pruneExpired(String userSessions) {
		Set<String> sessionIds = redis.opsForSet().members(userSessions);
		if (sessionIds == null) {
			return;
		}
		for (String sessionId : sessionIds) {
			if (!Boolean.TRUE.equals(redis.hasKey(SESSION + sessionId))) {
				redis.opsForSet().remove(userSessions, sessionId);
			}
		}
	}

	private Duration ttl() {
		return appProperties.jwt().refreshTtl();
	}

	private String newToken() {
		byte[] bytes = new byte[TOKEN_BYTES];
		secureRandom.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static String sha256(String value) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
