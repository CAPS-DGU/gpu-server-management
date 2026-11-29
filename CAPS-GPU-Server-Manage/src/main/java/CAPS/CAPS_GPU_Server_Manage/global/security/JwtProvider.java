package CAPS.CAPS_GPU_Server_Manage.global.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/** 액세스 토큰(JWT, HS256)의 발급과 검증 */
@Component
public class JwtProvider {

	private static final String CLAIM_SESSION = "sid";

	/** HS256 서명 키의 최소 길이(바이트) */
	private static final int MIN_SECRET_BYTES = 32;

	private final SecretKey key;
	private final Duration accessTtl;

	public JwtProvider(AppProperties appProperties) {
		byte[] secret = appProperties.jwt().secret().getBytes(StandardCharsets.UTF_8);
		// 키가 짧으면 애플리케이션이 시작되지 않는다. 오류 메시지는 로그에 남으므로 값을 넣지 않는다
		if (secret.length < MIN_SECRET_BYTES) {
			throw new IllegalStateException("액세스 토큰 서명 키(JWT_SECRET)는 32바이트 이상이어야 합니다.");
		}
		this.key = Keys.hmacShaKeyFor(secret);
		this.accessTtl = appProperties.jwt().accessTtl();
	}

	/** 토큰에는 사용자 id와 로그인 세션 id만 담는다. 역할과 상태는 요청마다 DB에서 조회한다. */
	public String createAccessToken(Long userId, Long sessionId) {
		Instant now = Instant.now();
		return Jwts.builder()
				.subject(String.valueOf(userId))
				.claim(CLAIM_SESSION, sessionId)
				.issuedAt(Date.from(now))
				.expiration(Date.from(now.plus(accessTtl)))
				.signWith(key, Jwts.SIG.HS256)
				.compact();
	}

	public long accessTtlSeconds() {
		return accessTtl.toSeconds();
	}

	/** 만료된 토큰은 TOKEN_EXPIRED, 그 밖의 문제는 TOKEN_INVALID */
	public AccessTokenClaims parse(String token) {
		try {
			Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
			Long userId = Long.valueOf(claims.getSubject());
			Long sessionId = claims.get(CLAIM_SESSION) instanceof Number number ? number.longValue() : null;
			return new AccessTokenClaims(userId, sessionId);
		} catch (ExpiredJwtException e) {
			throw new ApiException(ErrorCode.TOKEN_EXPIRED);
		} catch (JwtException | IllegalArgumentException e) {
			throw new ApiException(ErrorCode.TOKEN_INVALID);
		}
	}

	public record AccessTokenClaims(Long userId, Long sessionId) {
	}
}
