package CAPS.CAPS_GPU_Server_Manage.user.domain;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;

/**
 * 사용자가 붙여 넣은 SSH 공개 키 한 줄("종류 본문 설명")을 검사한 결과.
 * 허용하는 종류는 ssh-ed25519, ssh-rsa(2048비트 이상), ecdsa-sha2-nistp256/384/521이다(API 명세서 4.4).
 * 종류 이름만 확인하지 않고 본문을 디코딩해 내부 구조까지 검사하며, 맞지 않으면 SSH_KEY_INVALID로 거절한다.
 *
 * @param keyType     종류. 예: ssh-ed25519
 * @param line        저장할 한 줄. 종류, 본문, 설명을 공백 하나로 구분한다
 * @param fingerprint 지문. ssh-keygen -l 이 출력하는 SHA256:… 형식
 */
public record SshPublicKey(String keyType, String line, String fingerprint) {

	private static final String ED25519 = "ssh-ed25519";
	private static final String RSA = "ssh-rsa";
	private static final String ECDSA_PREFIX = "ecdsa-sha2-";
	/** ECDSA 종류별로 좌표 하나가 차지하는 바이트 수 */
	private static final Map<String, Integer> ECDSA_COORDINATE_BYTES = Map.of(
			ECDSA_PREFIX + "nistp256", 32,
			ECDSA_PREFIX + "nistp384", 48,
			ECDSA_PREFIX + "nistp521", 66);

	private static final int ED25519_KEY_BYTES = 32;
	private static final int MIN_RSA_BITS = 2048;
	/** OpenSSH가 읽는 RSA 키의 최대 크기 */
	private static final int MAX_RSA_BITS = 16384;
	/** 입력 길이 한도. 가장 긴 키(RSA 16384비트)에 설명이 붙어도 들어간다 */
	private static final int MAX_LENGTH = 4096;

	public static SshPublicKey parse(String input) {
		String text = input == null ? "" : input.strip();
		if (text.contains("PRIVATE KEY-----") || text.startsWith("PuTTY-User-Key-File")) {
			throw invalid("개인 키는 등록할 수 없습니다. 공개 키(.pub) 파일의 내용을 붙여 넣어 주세요.");
		}
		if (text.isEmpty() || text.length() > MAX_LENGTH) {
			throw invalid();
		}
		// 이 줄은 접속을 허용할 키 목록(authorized_keys)에 그대로 들어간다.
		// 줄바꿈이 섞이면 검사하지 않은 줄이 끼어들 수 있으므로 한 줄만 허용한다
		if (text.chars().anyMatch(c -> Character.isISOControl(c) && c != '\t')) {
			throw invalid("공개 키는 한 줄이어야 합니다. 공개 키(.pub) 파일의 내용을 키 하나만 붙여 넣어 주세요.");
		}

		String[] parts = text.split("[ \t]+", 3);
		if (parts.length < 2) {
			throw invalid();
		}
		String keyType = parts[0];
		if (!ED25519.equals(keyType) && !RSA.equals(keyType) && !ECDSA_COORDINATE_BYTES.containsKey(keyType)) {
			throw invalid("지원하지 않는 키 종류입니다. ssh-ed25519, ssh-rsa, ecdsa-sha2-nistp256/384/521 키를 등록할 수 있습니다.");
		}
		byte[] blob;
		try {
			blob = Base64.getDecoder().decode(parts[1]);
		} catch (IllegalArgumentException e) {
			throw invalid();
		}
		verifyStructure(keyType, ByteBuffer.wrap(blob));

		// 본문은 다시 인코딩해 표기를 통일하고, 설명은 있으면 그대로 붙인다
		String comment = parts.length == 3 ? parts[2].replace('\t', ' ').strip() : "";
		String line = keyType + " " + Base64.getEncoder().encodeToString(blob) + (comment.isEmpty() ? "" : " " + comment);
		return new SshPublicKey(keyType, line, fingerprint(blob));
	}

	/** 본문(RFC 4253 6.6)이 키 종류에 맞는 구조인지 검사한다. 남는 바이트가 있어도 거절한다. */
	private static void verifyStructure(String keyType, ByteBuffer blob) {
		// 본문 맨 앞에도 종류 이름이 들어 있다. 앞에 적힌 종류와 같아야 한다
		if (!keyType.equals(text(next(blob)))) {
			throw invalid();
		}
		if (ED25519.equals(keyType)) {
			if (next(blob).length != ED25519_KEY_BYTES) {
				throw invalid();
			}
		} else if (RSA.equals(keyType)) {
			BigInteger exponent = number(next(blob));
			BigInteger modulus = number(next(blob));
			if (exponent.signum() <= 0 || modulus.signum() <= 0 || modulus.bitLength() > MAX_RSA_BITS) {
				throw invalid();
			}
			if (modulus.bitLength() < MIN_RSA_BITS) {
				throw invalid("RSA 키는 2048비트 이상이어야 합니다.");
			}
		} else {
			// ECDSA: 곡선 이름 다음에 압축하지 않은 점(0x04, X, Y)이 온다
			String curve = keyType.substring(ECDSA_PREFIX.length());
			int coordinateBytes = ECDSA_COORDINATE_BYTES.get(keyType);
			if (!curve.equals(text(next(blob)))) {
				throw invalid();
			}
			byte[] point = next(blob);
			if (point.length != 1 + 2 * coordinateBytes || point[0] != 0x04) {
				throw invalid();
			}
		}
		if (blob.hasRemaining()) {
			throw invalid();
		}
	}

	/** 본문에서 다음 값을 읽는다. 값마다 앞에 4바이트 길이가 붙어 있다. */
	private static byte[] next(ByteBuffer blob) {
		if (blob.remaining() < Integer.BYTES) {
			throw invalid();
		}
		int length = blob.getInt();
		if (length < 0 || length > blob.remaining()) {
			throw invalid();
		}
		byte[] value = new byte[length];
		blob.get(value);
		return value;
	}

	private static String text(byte[] value) {
		return new String(value, StandardCharsets.US_ASCII);
	}

	/** 부호 있는 큰 정수(mpint) */
	private static BigInteger number(byte[] value) {
		if (value.length == 0) {
			throw invalid();
		}
		return new BigInteger(value);
	}

	/** 본문의 SHA-256을 패딩 없는 Base64로 인코딩한다. OpenSSH의 지문과 같은 방식이다. */
	private static String fingerprint(byte[] blob) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(blob);
			return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static ApiException invalid() {
		return new ApiException(ErrorCode.SSH_KEY_INVALID);
	}

	private static ApiException invalid(String message) {
		return new ApiException(ErrorCode.SSH_KEY_INVALID, message);
	}
}
