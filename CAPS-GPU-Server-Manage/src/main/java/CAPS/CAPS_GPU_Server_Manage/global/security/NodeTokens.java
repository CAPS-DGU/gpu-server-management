package CAPS.CAPS_GPU_Server_Manage.global.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 장비별 토큰. 원문은 연결 보고의 응답으로 한 번만 Runner에 전달하고, DB에는 SHA-256(16진수)만 저장한다.
 * 토큰은 난수 32바이트를 URL-safe Base64로 바꾼 값에 접두어를 붙인 것이다. 접두어는 로그나 설정 파일에서 공용 토큰과 구별하려고 붙인다.
 */
public final class NodeTokens {

	public static final String PREFIX = "tfxn_";

	private static final SecureRandom RANDOM = new SecureRandom();

	private NodeTokens() {
	}

	public static String generate() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	public static String hash(String token) {
		try {
			return HexFormat.of().formatHex(
					MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
