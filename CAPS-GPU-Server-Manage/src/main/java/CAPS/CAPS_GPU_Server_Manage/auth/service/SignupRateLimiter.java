package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;

/** 같은 IP의 회원 가입 요청 수를 한 시간 단위로 센다. */
@Component
public class SignupRateLimiter {

	private final int maxPerWindow;
	private final AttemptWindow requestsByIp = new AttemptWindow(Duration.ofHours(1));

	public SignupRateLimiter(AppProperties appProperties) {
		this.maxPerWindow = appProperties.signup().maxPerIpPerHour();
	}

	/** 한도 안이면 이번 요청을 세고 true를 돌려준다. */
	public boolean tryAcquire(String ip) {
		return requestsByIp.tryAdd(ip, maxPerWindow, Instant.now());
	}

	/** 한 시간이 지난 기록을 치운다. */
	@Scheduled(fixedDelay = 10 * 60 * 1000)
	public void cleanUp() {
		requestsByIp.cleanUp(Instant.now());
	}
}
