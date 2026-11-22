package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.auth.domain.RefreshToken;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.IssuedRefreshToken;
import CAPS.CAPS_GPU_Server_Manage.auth.repository.RefreshTokenRepository;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 리프레시 토큰의 발급, 교체, 폐기. 다른 도메인의 서비스에 의존하지 않는다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

	/** 무작위 256비트 */
	private static final int TOKEN_BYTES = 32;

	private final RefreshTokenRepository refreshTokenRepository;
	private final AppProperties appProperties;
	private final SecureRandom secureRandom = new SecureRandom();

	@Transactional
	public IssuedRefreshToken issue(Long userId) {
		byte[] bytes = new byte[TOKEN_BYTES];
		secureRandom.nextBytes(bytes);
		String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		Instant expiresAt = Instant.now().plus(appProperties.jwt().refreshTtl());
		RefreshToken saved = refreshTokenRepository.save(RefreshToken.of(userId, sha256(rawToken), expiresAt));
		return new IssuedRefreshToken(saved.getId(), rawToken);
	}

	/** 쿠키로 전달된 원문에 해당하는, 아직 만료되지 않은 토큰 */
	@Transactional(readOnly = true)
	public Optional<RefreshToken> findValid(String rawToken) {
		if (rawToken == null || rawToken.isBlank()) {
			return Optional.empty();
		}
		return refreshTokenRepository.findValidByHash(sha256(rawToken), Instant.now());
	}

	/** 사용한 토큰을 삭제하고 새 토큰을 발급한다. 같은 토큰으로 동시에 들어온 요청은 하나만 통과한다. */
	@Transactional
	public IssuedRefreshToken rotate(RefreshToken current) {
		if (refreshTokenRepository.revoke(current.getId()) == 0) {
			throw new ApiException(ErrorCode.TOKEN_INVALID);
		}
		return issue(current.getUserId());
	}

	@Transactional
	public void revoke(String rawToken) {
		if (rawToken != null && !rawToken.isBlank()) {
			refreshTokenRepository.revokeByHash(sha256(rawToken));
		}
	}

	/** keepId를 제외하고 이 사용자의 토큰을 모두 폐기한다. keepId가 없으면 전부 폐기한다. */
	@Transactional
	public void revokeOthers(Long userId, Long keepId) {
		if (keepId == null) {
			refreshTokenRepository.revokeAllOfUser(userId);
		} else {
			refreshTokenRepository.revokeOthersOfUser(userId, keepId);
		}
	}

	/** 만료된 토큰 정리. 하루에 한 번 */
	@Scheduled(cron = "0 0 4 * * *")
	@Transactional
	public void purgeExpired() {
		long purged = refreshTokenRepository.purgeExpired(Instant.now());
		if (purged > 0) {
			log.info("만료된 리프레시 토큰 정리 {}건", purged);
		}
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
