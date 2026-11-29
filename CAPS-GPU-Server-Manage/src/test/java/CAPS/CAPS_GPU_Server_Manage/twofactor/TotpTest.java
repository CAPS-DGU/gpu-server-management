package CAPS.CAPS_GPU_Server_Manage.twofactor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import CAPS.CAPS_GPU_Server_Manage.twofactor.service.Totp;

/** RFC 6238 부록 B의 SHA-1 시험 값(8자리 값의 뒤 6자리) */
class TotpTest {

	/** ASCII "12345678901234567890"의 Base32 */
	private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

	@Test
	@DisplayName("RFC 6238 시험 값과 같은 코드를 만든다")
	void rfcVectors() {
		assertThat(Totp.code(SECRET, Totp.stepAt(59))).isEqualTo("287082");
		assertThat(Totp.code(SECRET, Totp.stepAt(1111111109))).isEqualTo("081804");
		assertThat(Totp.code(SECRET, Totp.stepAt(1234567890))).isEqualTo("005924");
		assertThat(Totp.code(SECRET, Totp.stepAt(2000000000))).isEqualTo("279037");
	}

	@Test
	@DisplayName("앞뒤 한 칸까지 받고, 형식이 아니거나 두 칸 넘게 차이 나면 받지 않는다")
	void window() {
		long now = Totp.stepAt(1234567890);
		assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, now - 1), now)).isEqualTo(now - 1);
		assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, now + 1), now)).isEqualTo(now + 1);
		assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, now - 2), now)).isEqualTo(-1);
		assertThat(Totp.matchingStep(SECRET, "12a456", now)).isEqualTo(-1);
		assertThat(Totp.newSecret()).matches("[A-Z2-7]{32}");
	}
}
