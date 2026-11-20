package CAPS.CAPS_GPU_Server_Manage.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 내부 API 토큰의 판정. 토큰을 넣지 않은 서버는 통합 테스트로 띄울 수 없어 여기서 본다. */
class InternalTokenFilterTest {

	@Test
	@DisplayName("서버에 토큰을 넣지 않았으면 무엇을 보내도 맞지 않는다")
	void refusesEverythingWithoutConfiguredToken() {
		for (String configured : new String[] { null, "", "   " }) {
			InternalTokenFilter filter = new InternalTokenFilter(configured, "RUNNER", null);

			assertThat(filter.matches(null)).isFalse();
			assertThat(filter.matches("Bearer ")).isFalse();
			assertThat(filter.matches("Bearer    ")).isFalse();
			assertThat(filter.matches("Bearer null")).isFalse();
		}
	}

	@Test
	@DisplayName("Bearer 뒤의 값이 서버의 토큰과 같을 때만 맞는다")
	void matchesOnlyTheExactToken() {
		String token = UUID.randomUUID().toString();
		InternalTokenFilter filter = new InternalTokenFilter(token, "RUNNER", null);

		assertThat(filter.matches("Bearer " + token)).isTrue();
		assertThat(filter.matches(token)).isFalse();
		assertThat(filter.matches("Bearer " + token + "x")).isFalse();
		assertThat(filter.matches("Bearer " + token.substring(1))).isFalse();
		assertThat(filter.matches("Bearer ")).isFalse();
		assertThat(filter.matches(null)).isFalse();
	}
}
