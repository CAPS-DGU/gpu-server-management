package CAPS.CAPS_GPU_Server_Manage.user.domain;

import java.security.SecureRandom;

/**
 * 관리자가 비밀번호를 초기화할 때 발급하는 임시 비밀번호. "k7Pm-x3Qd-9hTw" 형식이다.
 * 사람이 옮겨 적는 값이라 혼동하기 쉬운 문자(0과 O, 1과 l과 I)는 사용하지 않는다. 비밀번호 규칙(PasswordPolicy)을 지킨다.
 */
public final class TemporaryPassword {

	private static final String LETTERS = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ";
	private static final String DIGITS = "23456789";
	private static final String ALPHABET = LETTERS + DIGITS;

	private static final int GROUPS = 3;
	private static final int GROUP_LENGTH = 4;

	private TemporaryPassword() {
	}

	public static String generate(SecureRandom random) {
		while (true) {
			StringBuilder value = new StringBuilder();
			boolean hasLetter = false;
			boolean hasDigit = false;
			for (int i = 0; i < GROUPS * GROUP_LENGTH; i++) {
				if (i > 0 && i % GROUP_LENGTH == 0) {
					value.append('-');
				}
				char picked = ALPHABET.charAt(random.nextInt(ALPHABET.length()));
				hasLetter |= Character.isLetter(picked);
				hasDigit |= Character.isDigit(picked);
				value.append(picked);
			}
			// 영문과 숫자가 모두 포함된 값이 나올 때까지 다시 생성한다
			if (hasLetter && hasDigit) {
				return value.toString();
			}
		}
	}
}
