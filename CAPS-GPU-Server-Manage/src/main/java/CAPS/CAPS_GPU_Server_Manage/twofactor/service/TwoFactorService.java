package CAPS.CAPS_GPU_Server_Manage.twofactor.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.twofactor.domain.RecoveryCode;
import CAPS.CAPS_GPU_Server_Manage.twofactor.domain.RecoveryCodeRepository;
import CAPS.CAPS_GPU_Server_Manage.twofactor.dto.TwoFactorDtos;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 2단계 로그인(TOTP). 설정은 비밀 값을 Redis에 잠시 두었다가, 사용자가 인증 앱의 코드를 맞히면 암호화해 저장하고 복구 코드 10개를 준다.
 * 로그인할 때는 비밀번호가 맞은 뒤 일회용 challenge를 주고, challenge와 코드(또는 복구 코드)로 로그인을 끝낸다.
 * 같은 코드를 두 번 쓰지 못하게 마지막으로 받은 시간 칸을 기억하고, challenge 하나에 코드는 5번까지만 받는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TwoFactorService {

	public static final String ISSUER = "DGU GPU Cloud";
	public static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
	private static final Duration SETUP_TTL = Duration.ofMinutes(10);
	private static final int MAX_TRIES = 5;
	private static final String SETUP = "2fa:setup:";
	private static final String LAST_STEP = "2fa:last:";
	private static final String CHALLENGE = "2fa:challenge:";
	private static final String TRIES = "2fa:tries:";
	/** 사용자별 틀린 코드 수(challenge를 새로 받아도 이어서 센다). 이만큼 틀리면 FAIL_WINDOW 동안 2단계 로그인을 멈춘다 */
	private static final String FAILS = "2fa:fails:";
	static final int MAX_FAILS_PER_USER = 10;
	static final Duration FAIL_WINDOW = Duration.ofMinutes(15);
	private static final String CODE_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
	private static final SecureRandom RANDOM = new SecureRandom();

	private final UserRepository userRepository;
	private final RecoveryCodeRepository recoveryCodes;
	private final SecretBox secretBox;
	private final StringRedisTemplate redis;
	private final CAPS.CAPS_GPU_Server_Manage.event.service.EventService eventService;
	private final PasswordEncoder passwordEncoder;
	private final AppProperties properties;
	private final Clock clock;

	/** 이 계정에 2단계 로그인이 필수인지(관리자이고 서버 설정이 켜져 있을 때) */
	public boolean isRequired(Role role) {
		return properties.auth().requireTwoFactorForAdmins() && role == Role.ADMIN;
	}

	@Transactional(readOnly = true)
	public TwoFactorDtos.Status status(Long userId) {
		User user = user(userId);
		return new TwoFactorDtos.Status(user.isTwoFactorEnabled(), user.getTotpEnabledAt(), isRequired(user.getRole()),
				user.isTwoFactorEnabled() ? recoveryCodes.countByUserIdAndUsedAtIsNull(userId) : 0);
	}

	@Transactional(readOnly = true)
	public TwoFactorDtos.Setup setup(Long userId) {
		User user = user(userId);
		if (user.isTwoFactorEnabled()) {
			throw new ApiException(ErrorCode.TWO_FACTOR_STATE, "2단계 로그인이 이미 켜져 있습니다.");
		}
		String secret = Totp.newSecret();
		redis.opsForValue().set(SETUP + userId, secret, SETUP_TTL);
		String label = URLEncoder.encode(ISSUER + ":" + user.getStudentNo(), StandardCharsets.UTF_8).replace("+", "%20");
		String uri = "otpauth://totp/" + label + "?secret=" + secret + "&issuer="
				+ URLEncoder.encode(ISSUER, StandardCharsets.UTF_8).replace("+", "%20") + "&algorithm=SHA1&digits=6&period=30";
		return new TwoFactorDtos.Setup(secret, uri);
	}

	/** 설정 끝내기. 인증 앱의 코드가 맞으면 켜고 복구 코드를 준다 */
	@Transactional
	public TwoFactorDtos.RecoveryCodes enable(Long userId, String code) {
		User user = user(userId);
		if (user.isTwoFactorEnabled()) {
			throw new ApiException(ErrorCode.TWO_FACTOR_STATE, "2단계 로그인이 이미 켜져 있습니다.");
		}
		String secret = redis.opsForValue().get(SETUP + userId);
		if (secret == null) {
			throw new ApiException(ErrorCode.TWO_FACTOR_STATE, "설정 시간이 지났습니다. 처음부터 다시 설정해 주세요.");
		}
		long step = Totp.matchingStep(secret, normalize(code), nowStep());
		if (step < 0) {
			throw new ApiException(ErrorCode.TWO_FACTOR_CODE_INVALID);
		}
		redis.delete(SETUP + userId);
		user.enableTwoFactor(secretBox.seal(secret), clock.instant());
		rememberStep(userId, step);
		log.info("2단계 로그인 켬 userId={}", userId);
		return newRecoveryCodes(user);
	}

	@Transactional
	public void disable(Long userId, String password) {
		User user = user(userId);
		if (!user.isTwoFactorEnabled()) {
			throw new ApiException(ErrorCode.TWO_FACTOR_STATE, "2단계 로그인이 꺼져 있습니다.");
		}
		checkPassword(user, password);
		if (isRequired(user.getRole())) {
			throw new ApiException(ErrorCode.TWO_FACTOR_REQUIRED);
		}
		user.disableTwoFactor();
		recoveryCodes.deleteByUserId(userId);
		log.info("2단계 로그인 끔 userId={}", userId);
	}

	@Transactional
	public TwoFactorDtos.RecoveryCodes regenerateRecoveryCodes(Long userId, String password) {
		User user = user(userId);
		if (!user.isTwoFactorEnabled()) {
			throw new ApiException(ErrorCode.TWO_FACTOR_STATE, "2단계 로그인이 꺼져 있습니다.");
		}
		checkPassword(user, password);
		recoveryCodes.deleteByUserId(userId);
		log.info("복구 코드 다시 만듦 userId={}", userId);
		return newRecoveryCodes(user);
	}

	/** 관리자가 사용자의 2단계 로그인을 끈다(인증 앱과 복구 코드를 모두 잃었을 때). 필수인 계정은 다음 로그인에서 다시 설정한다 */
	@Transactional
	public void reset(Long adminId, Long userId) {
		User user = user(userId);
		user.disableTwoFactor();
		recoveryCodes.deleteByUserId(userId);
		redis.delete(LAST_STEP + userId);
		log.info("2단계 로그인 초기화 userId={} adminId={}", userId, adminId);
	}

	/** 비밀번호가 맞은 계정에 일회용 challenge를 준다 */
	public String createChallenge(Long userId) {
		requireNotPaused(userId);
		String challenge = randomToken();
		redis.opsForValue().set(CHALLENGE + sha256(challenge), String.valueOf(userId), CHALLENGE_TTL);
		return challenge;
	}

	/** challenge와 코드(인증 앱 또는 복구 코드)를 확인하고 사용자 id를 반환한다. 맞으면 challenge를 지운다 */
	@Transactional
	public Long completeChallenge(String challenge, String code) {
		String key = sha256(challenge);
		String userId = redis.opsForValue().get(CHALLENGE + key);
		if (userId == null) {
			throw new ApiException(ErrorCode.TWO_FACTOR_CHALLENGE_EXPIRED);
		}
		Long tries = redis.opsForValue().increment(TRIES + key);
		redis.expire(TRIES + key, CHALLENGE_TTL);
		if (tries != null && tries > MAX_TRIES) {
			redis.delete(List.of(CHALLENGE + key, TRIES + key));
			throw new ApiException(ErrorCode.TWO_FACTOR_CHALLENGE_EXPIRED);
		}
		User user = user(Long.valueOf(userId));
		requireNotPaused(user.getId());
		if (!user.isTwoFactorEnabled() || !verify(user, code)) {
			log.info("2단계 로그인 코드 틀림 userId={} tries={}", userId, tries);
			countFailure(user);
			throw new ApiException(ErrorCode.TWO_FACTOR_CODE_INVALID);
		}
		redis.delete(List.of(CHALLENGE + key, TRIES + key, FAILS + user.getId()));
		return user.getId();
	}

	private boolean verify(User user, String rawCode) {
		String code = normalize(rawCode);
		if (code.matches("\\d{6}")) {
			long step = Totp.matchingStep(secretBox.open(user.getTotpSecret()), code, nowStep());
			String last = redis.opsForValue().get(LAST_STEP + user.getId());
			if (step < 0 || (last != null && step <= Long.parseLong(last))) {
				return false;
			}
			rememberStep(user.getId(), step);
			return true;
		}
		return recoveryCodes.findFirstByUserIdAndCodeHashAndUsedAtIsNull(user.getId(), sha256(code.toLowerCase(Locale.ROOT)))
				.map(found -> {
					found.use(clock.instant());
					log.info("복구 코드 사용 userId={}", user.getId());
					return true;
				})
				.orElse(false);
	}

	private TwoFactorDtos.RecoveryCodes newRecoveryCodes(User user) {
		List<String> plain = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			StringBuilder code = new StringBuilder();
			for (int j = 0; j < 8; j++) {
				if (j == 4) {
					code.append('-');
				}
				code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
			}
			plain.add(code.toString());
		}
		recoveryCodes.saveAll(plain.stream().map(c -> RecoveryCode.of(user, sha256(c))).toList());
		return new TwoFactorDtos.RecoveryCodes(plain);
	}

	private void rememberStep(Long userId, long step) {
		redis.opsForValue().set(LAST_STEP + userId, String.valueOf(step), Duration.ofMinutes(3));
	}

	private long nowStep() {
		return Totp.stepAt(clock.instant().getEpochSecond());
	}

	private void checkPassword(User user, String password) {
		if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
			throw new ApiException(ErrorCode.PASSWORD_MISMATCH);
		}
	}

	private User user(Long userId) {
		return userRepository.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private static String normalize(String code) {
		return code == null ? "" : code.replaceAll("\\s", "");
	}

	private static String randomToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	static String sha256(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** 지금 시각(테스트용) */
	Instant now() {
		return clock.instant();
	}

	/** 비밀번호를 아는 사람이 challenge를 계속 새로 받아 코드를 맞히지 못하도록, 사용자별로 틀린 수를 센다 */
	private void countFailure(User user) {
		Long fails = redis.opsForValue().increment(FAILS + user.getId());
		if (fails != null && fails == 1) {
			redis.expire(FAILS + user.getId(), FAIL_WINDOW);
		}
		if (fails != null && fails == MAX_FAILS_PER_USER) {
			log.warn("2단계 로그인 코드를 여러 번 틀려 멈춤 userId={}", user.getId());
			// 비밀번호가 맞은 뒤의 실패이므로 비밀번호가 새었을 수 있다. 계정 주인에게 알린다
			eventService.recordSigninPaused(user, FAIL_WINDOW.toMinutes());
		}
	}

	private void requireNotPaused(Long userId) {
		String fails = redis.opsForValue().get(FAILS + userId);
		if (fails != null && Long.parseLong(fails) >= MAX_FAILS_PER_USER) {
			throw new ApiException(ErrorCode.TOO_MANY_REQUESTS, "인증 코드를 여러 번 틀려 2단계 로그인을 잠시 멈췄습니다. 15분 뒤에 다시 시도해 주세요.");
		}
	}
}
