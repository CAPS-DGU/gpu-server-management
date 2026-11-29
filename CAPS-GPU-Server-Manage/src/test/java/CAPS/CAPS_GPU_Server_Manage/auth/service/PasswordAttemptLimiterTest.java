package CAPS.CAPS_GPU_Server_Manage.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;

/** 비밀번호 오류 횟수 제한. 계정별 3번, IP별 5번, 15분으로 설정해 확인한다. */
class PasswordAttemptLimiterTest {

	private static final String IP = "203.0.113.5";

	private final MovingClock clock = new MovingClock();
	private final PasswordAttemptLimiter limiter = new PasswordAttemptLimiter(settings(3, 5), clock);

	@Test
	@DisplayName("같은 계정으로 한도만큼 틀리면 차단되고, 정해 둔 시간이 지나면 다시 허용된다")
	void accountIsBlockedForTheWindow() {
		for (int i = 0; i < 3; i++) {
			assertThat(limiter.tryAcquire("2021110001", IP)).isTrue();
		}
		assertThat(limiter.tryAcquire("2021110001", IP)).isFalse();
		// 다른 IP에서 요청해도 같은 계정은 차단되어 있고, 다른 계정은 그대로 허용된다
		assertThat(limiter.tryAcquire("2021110001", "203.0.113.6")).isFalse();
		assertThat(limiter.tryAcquire("2021110002", IP)).isTrue();

		clock.advance(Duration.ofMinutes(15).plusSeconds(1));
		assertThat(limiter.tryAcquire("2021110001", IP)).isTrue();
	}

	@Test
	@DisplayName("맞는 비밀번호를 입력하면 계정의 횟수가 초기화되고, 이번 시도는 IP의 횟수에서도 제외된다")
	void successClearsTheAccount() {
		assertThat(limiter.tryAcquire("2021110003", IP)).isTrue();
		assertThat(limiter.tryAcquire("2021110003", IP)).isTrue();
		assertThat(limiter.tryAcquire("2021110003", IP)).isTrue();
		limiter.succeeded("2021110003", IP);

		// 계정은 처음부터 다시 3번이 허용된다. IP에는 틀린 2번만 남아 있어 3번이 더 허용된다
		for (int i = 0; i < 3; i++) {
			assertThat(limiter.tryAcquire("2021110003", IP)).isTrue();
		}
		assertThat(limiter.tryAcquire("2021110003", IP)).isFalse();
		assertThat(limiter.tryAcquire("2021110004", IP)).isFalse();
	}

	@Test
	@DisplayName("학번을 바꿔 가며 틀려도 같은 IP의 한도에서 차단되고, IP 없이 호출하면 계정으로만 센다")
	void ipIsBlockedAcrossAccounts() {
		for (int i = 0; i < 5; i++) {
			assertThat(limiter.tryAcquire("guess000" + i, IP)).isTrue();
		}
		assertThat(limiter.tryAcquire("guess0009", IP)).isFalse();
		// 차단된 시도는 계정의 횟수로 세지 않는다. 다른 IP에서는 같은 학번으로 한도까지 시도할 수 있다
		for (int i = 0; i < 3; i++) {
			assertThat(limiter.tryAcquire("guess0009", "203.0.113.7")).isTrue();
		}

		// 비밀번호 변경처럼 IP 없이 호출하면 차단된 IP와 상관없이 계정의 한도만 확인한다
		for (int i = 0; i < 3; i++) {
			assertThat(limiter.tryAcquire("2021110005", null)).isTrue();
		}
		assertThat(limiter.tryAcquire("2021110005", null)).isFalse();
	}

	private static AppProperties settings(int perAccount, int perIp) {
		AppProperties.Auth auth = new AppProperties.Auth(false,
				new AppProperties.Auth.PasswordAttempts(Duration.ofMinutes(15), perAccount, perIp), false, java.time.Duration.ZERO);
		return new AppProperties(null, null, auth, null, null, null, null, null, null, null, null, null, null, null);
	}

	/** 테스트에서 시간을 건너뛸 수 있는 Clock */
	private static final class MovingClock extends Clock {

		private Instant now = Instant.parse("2026-11-22T00:00:00Z");

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}
}
