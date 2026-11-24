package CAPS.CAPS_GPU_Server_Manage.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 내부 API의 토큰 검증. 통합 테스트는 토큰을 설정한 애플리케이션 하나를 함께 사용하므로, 토큰을 설정하지 않은 경우는 여기서 확인한다. */
class InternalTokenFilterTest {

	@Test
	@DisplayName("서버에 토큰을 설정하지 않았으면 어떤 값을 보내도 통과하지 못한다")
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
	@DisplayName("Bearer 뒤의 값이 서버의 토큰과 일치할 때만 통과한다")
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
