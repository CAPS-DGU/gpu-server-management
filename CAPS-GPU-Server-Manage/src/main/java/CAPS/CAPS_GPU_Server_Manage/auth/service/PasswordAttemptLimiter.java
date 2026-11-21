package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;

/**
 * 비밀번호를 틀린 횟수를 계정(학번)과 IP마다 센다. 정해 둔 시간 안에 한도만큼 틀리면, 그 시간이 지날 때까지
 * 그 계정이나 그 IP의 시도를 받지 않는다. 비밀번호를 하나씩 넣어 보는 공격을 느리게 만드는 장치다.
 * 막힌 동안에는 맞는 비밀번호도 받지 않는다. 받으면 막힌 동안에도 비밀번호를 계속 맞춰 볼 수 있다.
 * 없는 학번도 입력한 값 그대로 센다. 있는 학번만 막히면 그것으로 학번이 있는지 알 수 있기 때문이다.
 * 로그인과 비밀번호 변경(현재 비밀번호 확인)이 같은 횟수를 쓴다.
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
	 * 비밀번호를 확인해도 되는지 본다. 되면 틀린 것으로 먼저 세어 두고 true를 돌려준다. 맞는 비밀번호였으면 succeeded로 되돌린다.
	 * 막혀 있으면 세지 않고 false다. ip가 null이면 계정으로만 센다(로그인한 사용자의 비밀번호 변경).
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
	 * 맞는 비밀번호였다. 그 계정의 틀린 횟수를 지우고, IP에 세어 둔 이번 시도를 되돌린다.
	 * IP의 횟수는 지우지 않는다. 자기 계정으로 로그인해서 그 IP의 횟수를 지우고 남의 계정을 계속 시도하지 못하게 한다.
	 */
	public void succeeded(String studentNo, String ip) {
		failuresByAccount.clear(studentNo);
		if (ip != null) {
			failuresByIp.removeLast(ip);
		}
	}

	/** 시간이 지난 기록을 치운다. */
	@Scheduled(fixedDelay = 5 * 60 * 1000)
	public void cleanUp() {
		Instant now = clock.instant();
		failuresByAccount.cleanUp(now);
		failuresByIp.cleanUp(now);
	}
}
