package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;

/**
 * 비밀번호를 틀린 횟수를 계정(학번)과 IP마다 센다. 최근 일정 시간(app.auth.password-attempts.window) 동안 틀린 횟수가
 * 한도에 도달해 있으면 계정이나 IP의 시도를 거절한다. 가장 오래된 기록이 그 시간을 벗어나면 벗어난 수만큼 다시 시도할 수 있다.
 * 비밀번호를 하나씩 대입해 보는 공격을 늦추는 장치다.
 * 차단된 동안에는 맞는 비밀번호도 거절한다. 허용하면 차단된 동안에도 비밀번호를 계속 대입해 볼 수 있다.
 * 없는 학번도 입력한 값 그대로 센다. 있는 학번만 차단하면 차단 여부로 학번이 있는지 알 수 있기 때문이다.
 * 로그인과 비밀번호 변경(현재 비밀번호 확인)이 같은 횟수를 공유한다.
 */
@Component
public class PasswordAttemptLimiter {

	private final int maxPerAccount;
	private final int maxPerIp;
	private final AttemptWindow failuresByAccount;
	private final AttemptWindow failuresByIp;
	private final Clock clock;

	public PasswordAttemptLimiter(AppProperties appProperties, Clock clock) {
		AppProperties.Auth.PasswordAttempts settings = appProperties.auth().passwordAttempts();
		this.maxPerAccount = settings.maxFailuresPerAccount();
		this.maxPerIp = settings.maxFailuresPerIp();
		this.failuresByAccount = new AttemptWindow(settings.window());
		this.failuresByIp = new AttemptWindow(settings.window());
		this.clock = clock;
	}

	/**
	 * 비밀번호를 확인해도 되는지 판단한다. 되면 틀린 것으로 먼저 세어 두고 true를 반환한다. 맞는 비밀번호였으면 succeeded로 되돌린다.
	 * 차단된 상태면 세지 않고 false를 반환한다. ip가 null이면 계정으로만 센다(로그인한 사용자의 비밀번호 변경).
	 */
	public boolean tryAcquire(String studentNo, String ip) {
		Instant now = clock.instant();
		if (ip != null && !failuresByIp.tryAdd(ip, maxPerIp, now)) {
			return false;
		}
		if (!failuresByAccount.tryAdd(studentNo, maxPerAccount, now)) {
			if (ip != null) {
				failuresByIp.removeLast(ip);
			}
			return false;
		}
		return true;
	}

	/**
	 * 비밀번호가 맞았을 때 호출한다. 계정의 틀린 횟수를 초기화하고, IP에 세어 둔 이번 시도를 되돌린다.
	 * IP의 횟수는 초기화하지 않는다. 자기 계정으로 로그인해 IP의 횟수를 초기화한 뒤 다른 사용자 계정의 비밀번호를 계속 대입해 보지 못하게 한다.
	 */
	public void succeeded(String studentNo, String ip) {
		failuresByAccount.clear(studentNo);
		if (ip != null) {
			failuresByIp.removeLast(ip);
		}
	}

	/** 이 학번의 최근 실패 수. 로그인에 사람 확인이 필요한지 판단할 때 쓴다 */
	public int recentAccountFailures(String studentNo) {
		return failuresByAccount.count(studentNo, clock.instant());
	}

	/** 이 IP의 최근 실패 수 */
	public int recentIpFailures(String ip) {
		return ip == null ? 0 : failuresByIp.count(ip, clock.instant());
	}

	/** 시간이 지난 기록을 정리한다. */
	@Scheduled(fixedDelay = 5 * 60 * 1000)
	public void cleanUp() {
		Instant now = clock.instant();
		failuresByAccount.cleanUp(now);
		failuresByIp.cleanUp(now);
	}
}
