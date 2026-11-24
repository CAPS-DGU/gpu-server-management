package CAPS.CAPS_GPU_Server_Manage.user.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;

/**
 * 공개 키 형식 검사와 지문 계산.
 * 키는 ssh-keygen으로 만든 테스트용이고(개인 키는 만든 직후 삭제했다), 기대하는 지문은 ssh-keygen -lf 가 출력한 값이다.
 */
class SshPublicKeyTest {

	private static final String ED25519 = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJRM3Xd0OJ4BZsSlsX6R2YYs3uSjaxgbUqtQhlKi4B4z me@laptop";
	private static final String RSA_2048 =
			"ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQC5AwcjT/YzPMrgZhu7zQDSlJKoWBNRBhjeJAQ6Ofr8AWVKwmGM+E2qBbwq"
			+ "v3+LJDvlT1mnpvGzspuhnFqgiEFktJx9dAy2EBA31k+otVb1+q0WYdLH4k3wY1sE40hY89GVdE5LeF33ZN8XBgBxtoTw5OUG"
			+ "NCOLZWOWQxz1bVZ8ti91PZeJJ5UXvuzIyR6myNILhzgyUAxtwUwR2JoarapNCKHuVhEwT1fmk51P7hJxmiWF8nWL2YGMVYLf"
			+ "gj7wpucuoTci8vSazHrrksof8qU4wdYQ27HUTFFXJL/Ef0sBBeF4+/YXrZCDLu5CZhU0h15fZoXiP9HSViE29jpiyfV/ rsa"
			+ "2048@test";
	private static final String RSA_1024 =
			"ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAAAgQCzousXGLY0XHucGy9JCGbEYEPCDggw9vNArXhtm6nmTGR+iy3TIFE56k0C"
			+ "EiGB2nV+Lyg7tic7dEFr2FgAKt2swPc388aAsJ0JBb/gCQdMJODTUL8kdDtxlXIIiBBD5mw0JgIxCRhrcfAxAhZUR/1wuLfb"
			+ "v/9Oh5I7PQvzqnxZdQ== rsa1024@test";
	private static final String ECDSA_256 =
			"ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBO4TvZwO/8kOUF8hbOHA78fg"
			+ "dkw0qQulLdTIPuW+hrRFSywwl6G3CaexBzytiIlnbcaoOWOzlnEbB1XPWuNcy+U= p256@test";
	private static final String ECDSA_384 =
			"ecdsa-sha2-nistp384 AAAAE2VjZHNhLXNoYTItbmlzdHAzODQAAAAIbmlzdHAzODQAAABhBEm1gCZxA2WQ4ZcETlfmR4qu"
			+ "2/33Si99xH9p2GPOwwCWhrgeDihqj8QVhzq9Cf4owILoC4NB29ldXPy5nfC4/CdVm5mpHKQHvgd0EKAmeCmNiquAUW3DX6nV"
			+ "83o9sH1Rpg== p384@test";
	private static final String ECDSA_521 =
			"ecdsa-sha2-nistp521 AAAAE2VjZHNhLXNoYTItbmlzdHA1MjEAAAAIbmlzdHA1MjEAAACFBAETx5gjVq8VBwK+IAMGf6IP"
			+ "IOy+4eaSXMPlkMwJL6VCzUxY/JqOen5eOIWAyH/DT9qj1ihLBh2kHNUD2mv/tREbDwBaHiRSPXH/F2HdQT37v8TN3qAQuuvN"
			+ "E+05NoVdFiiZpzOeRAcoRnNLCYK5Kkr6pKjzRm5md9MTyB4x/5mUG6kPNg== p521@test";

	@ParameterizedTest(name = "{0}")
	@MethodSource("supportedKeys")
	@DisplayName("허용하는 종류의 키는 종류와 지문이 ssh-keygen의 출력과 같다")
	void acceptsSupportedKeys(String keyType, String line, String fingerprint) {
		SshPublicKey key = SshPublicKey.parse(line);

		assertThat(key.keyType()).isEqualTo(keyType);
		assertThat(key.fingerprint()).isEqualTo(fingerprint);
		assertThat(key.line()).isEqualTo(line);
	}

	static Stream<Arguments> supportedKeys() {
		return Stream.of(
				arguments("ssh-ed25519", ED25519, "SHA256:/TP9f+Ml1KCPfjSlO3zIgrZTbeNJwI4nJRzOH69p7S8"),
				arguments("ssh-rsa", RSA_2048, "SHA256:8vkHFhfu1d6QhPcxf3x+/y2X2D+iixCAdZS+OCKSNm4"),
				arguments("ecdsa-sha2-nistp256", ECDSA_256, "SHA256:zSoHmzxKFlIaCaj+hnEetUh7N7WHQ766zQssHuHSLfk"),
				arguments("ecdsa-sha2-nistp384", ECDSA_384, "SHA256:zmOZ9VVEXRP+iFKKsyECkISg3Y9UIC1ofFyUoxWF2xs"),
				arguments("ecdsa-sha2-nistp521", ECDSA_521, "SHA256:k5J/dzRzNGxjJadYAUkmTK/ynu0uOLs1RTPdV3VKxZE"));
	}

	@Test
	@DisplayName("앞뒤 공백과 탭은 정리하고, 설명은 있으면 남긴다")
	void normalizesSpacing() {
		String[] parts = ED25519.split(" ");
		String keyOnly = parts[0] + " " + parts[1];

		assertThat(SshPublicKey.parse("  " + parts[0] + "\t" + parts[1] + "   my laptop \n").line())
				.isEqualTo(keyOnly + " my laptop");
		assertThat(SshPublicKey.parse(keyOnly).line()).isEqualTo(keyOnly);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidKeys")
	@DisplayName("형식이 잘못된 입력은 SSH_KEY_INVALID로 거절한다")
	void rejectsInvalidKeys(String why, String input) {
		assertThatThrownBy(() -> SshPublicKey.parse(input))
				.isInstanceOfSatisfying(ApiException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SSH_KEY_INVALID));
	}

	static Stream<Arguments> invalidKeys() {
		String ed25519Blob = ED25519.split(" ")[1];
		byte[] uncompressedPoint = new byte[65];
		uncompressedPoint[0] = 0x04;
		byte[] compressedPoint = new byte[33];
		compressedPoint[0] = 0x02;
		return Stream.of(
				arguments("빈 값", "   "),
				arguments("종류만 있고 본문이 없음", "ssh-ed25519"),
				arguments("받지 않는 종류", "ssh-dss " + wire(ascii("ssh-dss"), new byte[32])),
				arguments("RSA 1024비트", RSA_1024),
				arguments("Base64가 아닌 본문", "ssh-ed25519 not*base64"),
				arguments("중간에서 잘린 본문", "ssh-ed25519 " + ed25519Blob.substring(0, 40)),
				arguments("앞에 적은 종류와 본문 안의 종류가 다름", "ssh-rsa " + ed25519Blob),
				arguments("ed25519 키가 32바이트가 아님", "ssh-ed25519 " + wire(ascii("ssh-ed25519"), new byte[31])),
				arguments("본문 뒤에 남는 값", "ssh-ed25519 " + wire(ascii("ssh-ed25519"), new byte[32], new byte[1])),
				arguments("RSA의 지수와 모듈러스가 비어 있음", "ssh-rsa " + wire(ascii("ssh-rsa"), new byte[0], new byte[0])),
				arguments("ECDSA의 곡선 이름이 종류와 다름",
						"ecdsa-sha2-nistp256 " + wire(ascii("ecdsa-sha2-nistp256"), ascii("nistp384"), uncompressedPoint)),
				arguments("ECDSA의 점이 압축 형식",
						"ecdsa-sha2-nistp256 " + wire(ascii("ecdsa-sha2-nistp256"), ascii("nistp256"), compressedPoint)),
				arguments("두 줄", ED25519 + "\n" + ED25519),
				arguments("앞에 옵션이 붙은 줄", "command=\"id\" " + ED25519),
				arguments("개인 키", "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXk=\n-----END OPENSSH PRIVATE KEY-----"),
				arguments("너무 긴 입력", ED25519 + " " + "x".repeat(4096)));
	}

	/** 값마다 4바이트 길이를 앞에 붙여 이은 SSH 본문을 Base64로 인코딩한다. */
	private static String wire(byte[]... values) {
		ByteArrayOutputStream blob = new ByteArrayOutputStream();
		for (byte[] value : values) {
			blob.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(value.length).array());
			blob.writeBytes(value);
		}
		return Base64.getEncoder().encodeToString(blob.toByteArray());
	}

	private static byte[] ascii(String value) {
		return value.getBytes(StandardCharsets.US_ASCII);
	}
}
