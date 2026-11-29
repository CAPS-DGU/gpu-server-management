package CAPS.CAPS_GPU_Server_Manage.twofactor.service;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * TOTP(RFC 6238): HMAC-SHA1, 6자리, 30초. 인증 앱(Google Authenticator, Microsoft Authenticator, 1Password 등)의 기본값과 같다.
 * 비밀 값은 Base32로 주고받는다(인증 앱이 QR 코드나 직접 입력으로 받는 형식).
 */
public final class Totp {

	public static final int STEP_SECONDS = 30;
	private static final int DIGITS = 6;
	private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
	private static final SecureRandom RANDOM = new SecureRandom();

	private Totp() {
	}

	/** 새 비밀 값(160비트) */
	public static String newSecret() {
		byte[] bytes = new byte[20];
		RANDOM.nextBytes(bytes);
		return base32(bytes);
	}

	public static long stepAt(long epochSeconds) {
		return Math.floorDiv(epochSeconds, STEP_SECONDS);
	}

	/** 그 시간 칸의 6자리 코드 */
	public static String code(String base32Secret, long step) {
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(decodeBase32(base32Secret), "HmacSHA1"));
			byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
			int offset = hash[hash.length - 1] & 0x0f;
			int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16) | ((hash[offset + 2] & 0xff) << 8)
					| (hash[offset + 3] & 0xff);
			return String.format("%0" + DIGITS + "d", binary % 1_000_000);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * 코드가 맞는 시간 칸. 시계 차이를 위해 앞뒤 한 칸까지 받는다. 맞지 않으면 -1.
	 * 같은 코드를 두 번 쓰지 못하게 하는 것(재사용 방지)은 호출하는 쪽이 마지막에 받은 칸으로 판단한다.
	 */
	public static long matchingStep(String base32Secret, String code, long nowStep) {
		if (code == null || !code.matches("\\d{6}")) {
			return -1;
		}
		for (long step = nowStep - 1; step <= nowStep + 1; step++) {
			if (java.security.MessageDigest.isEqual(code(base32Secret, step).getBytes(), code.getBytes())) {
				return step;
			}
		}
		return -1;
	}

	static String base32(byte[] bytes) {
		StringBuilder out = new StringBuilder();
		int buffer = 0;
		int bits = 0;
		for (byte b : bytes) {
			buffer = (buffer << 8) | (b & 0xff);
			bits += 8;
			while (bits >= 5) {
				out.append(BASE32.charAt((buffer >> (bits - 5)) & 31));
				bits -= 5;
			}
		}
		if (bits > 0) {
			out.append(BASE32.charAt((buffer << (5 - bits)) & 31));
		}
		return out.toString();
	}

	static byte[] decodeBase32(String text) {
		String s = text.replace("=", "").replace(" ", "").toUpperCase();
		ByteBuffer out = ByteBuffer.allocate(s.length() * 5 / 8);
		int buffer = 0;
		int bits = 0;
		for (char c : s.toCharArray()) {
			int v = BASE32.indexOf(c);
			if (v < 0) {
				throw new IllegalArgumentException("not base32");
			}
			buffer = (buffer << 5) | v;
			bits += 5;
			if (bits >= 8) {
				out.put((byte) ((buffer >> (bits - 8)) & 0xff));
				bits -= 8;
			}
		}
		return out.array();
	}
}
