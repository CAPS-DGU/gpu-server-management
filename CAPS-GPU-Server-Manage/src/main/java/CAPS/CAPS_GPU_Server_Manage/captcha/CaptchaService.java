package CAPS.CAPS_GPU_Server_Manage.captcha;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;

/**
 * 사람인지 확인(작업 증명). 서버가 임의의 salt와 0 이상 maxNumber 미만의 수 하나를 골라 SHA-256(salt + 수)를 문제로 내고,
 * 브라우저가 수를 하나씩 대입해 같은 해시를 찾는다(평균 maxNumber/2번). 문제에는 서버의 서명(HMAC)과 만료 시각이 붙어 있어
 * 서버는 아무것도 저장하지 않고 확인할 수 있고, 같은 답은 한 번만 받는다(Redis). 외부 서비스와 추적이 없다.
 */
@Service
public class CaptchaService {

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final String USED = "captcha:used:";

	private final AppProperties.Captcha settings;
	private final StringRedisTemplate redis;
	private final Clock clock;
	private final SecretKeySpec key;

	public CaptchaService(AppProperties properties, StringRedisTemplate redis, Clock clock) {
		this.settings = properties.captcha();
		this.redis = redis;
		this.clock = clock;
		this.key = new SecretKeySpec(hmac(new SecretKeySpec(properties.jwt().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"),
				"caps.captcha.v1"), "HmacSHA256");
	}

	/** 문제. algorithm은 항상 SHA-256 */
	public record Challenge(String algorithm, String challenge, String salt, int maxNumber, long expires, String signature) {
	}

	/** 답. 브라우저가 찾은 number와 문제에서 받은 salt, expires, signature */
	public record Solution(String salt, Integer number, Long expires, String signature) {
	}

	public Challenge challenge() {
		byte[] saltBytes = new byte[12];
		RANDOM.nextBytes(saltBytes);
		String salt = HexFormat.of().formatHex(saltBytes);
		int number = RANDOM.nextInt(settings.maxNumber());
		long expires = clock.instant().plus(settings.ttl()).getEpochSecond();
		String challenge = sha256(salt + number);
		return new Challenge("SHA-256", challenge, salt, settings.maxNumber(), expires, sign(challenge, salt, expires));
	}

	/** 답을 확인한다. 틀렸거나, 만료됐거나, 이미 쓴 답이면 CAPTCHA_INVALID */
	public void verify(Solution solution) {
		if (solution == null || solution.salt() == null || solution.number() == null || solution.expires() == null
				|| solution.signature() == null) {
			throw new ApiException(ErrorCode.CAPTCHA_REQUIRED);
		}
		long now = clock.instant().getEpochSecond();
		String challenge = sha256(solution.salt() + solution.number());
		boolean signed = MessageDigest.isEqual(sign(challenge, solution.salt(), solution.expires()).getBytes(StandardCharsets.UTF_8),
				solution.signature().getBytes(StandardCharsets.UTF_8));
		if (!signed || solution.expires() < now) {
			throw new ApiException(ErrorCode.CAPTCHA_INVALID);
		}
		Boolean first = redis.opsForValue().setIfAbsent(USED + solution.signature(), "1",
				Duration.ofSeconds(Math.max(1, solution.expires() - now + 5)));
		if (!Boolean.TRUE.equals(first)) {
			throw new ApiException(ErrorCode.CAPTCHA_INVALID);
		}
	}

	public boolean requiredForSignup() {
		return settings.provider() != CaptchaProvider.OFF && settings.signup();
	}

	/** 로그인에 사람 확인이 필요한지: 학번의 최근 실패가 한도 이상이거나 IP의 최근 실패가 IP 한도 이상 */
	public boolean requiredForLogin(int accountFailures, int ipFailures) {
		if (settings.provider() == CaptchaProvider.OFF) {
			return false;
		}
		return accountFailures >= settings.failuresBeforeLogin() || ipFailures >= settings.failuresBeforeLoginPerIp();
	}

	private String sign(String challenge, String salt, long expires) {
		return HexFormat.of().formatHex(hmac(key, challenge + "|" + salt + "|" + expires));
	}

	private static byte[] hmac(SecretKeySpec key, String data) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(key);
			return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	static String sha256(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}
}
