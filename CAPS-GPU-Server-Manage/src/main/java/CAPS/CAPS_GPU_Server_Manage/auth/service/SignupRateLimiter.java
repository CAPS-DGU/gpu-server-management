package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;

/**
 * 같은 IP의 회원 가입 요청 수를 한 시간 단위로 센다.
 * 메모리에만 두므로 서버를 다시 띄우면 초기화되고, 서버가 여러 대면 대마다 따로 센다.
 */
@Component
public class SignupRateLimiter {

	private static final Duration WINDOW = Duration.ofHours(1);

	private final int maxPerWindow;
	private final Map<String, Deque<Instant>> requestsByIp = new ConcurrentHashMap<>();

	public SignupRateLimiter(AppProperties appProperties) {
		this.maxPerWindow = appProperties.signup().maxPerIpPerHour();
	}

	/** 한도 안이면 이번 요청을 세고 true를 돌려준다. */
	public boolean tryAcquire(String ip) {
		Instant now = Instant.now();
		Instant cutoff = now.minus(WINDOW);
		boolean[] allowed = { false };
		requestsByIp.compute(ip, (key, times) -> {
			Deque<Instant> recent = times == null ? new ArrayDeque<>() : times;
			dropOlderThan(recent, cutoff);
			if (recent.size() < maxPerWindow) {
				recent.addLast(now);
				allowed[0] = true;
			}
			return recent.isEmpty() ? null : recent;
		});
		return allowed[0];
	}

	/** 한 시간이 지난 기록을 치운다. */
	@Scheduled(fixedDelay = 10 * 60 * 1000)
	public void cleanUp() {
		Instant cutoff = Instant.now().minus(WINDOW);
		requestsByIp.forEach((ip, unused) -> requestsByIp.computeIfPresent(ip, (key, times) -> {
			dropOlderThan(times, cutoff);
			return times.isEmpty() ? null : times;
		}));
	}

	private static void dropOlderThan(Deque<Instant> times, Instant cutoff) {
		while (!times.isEmpty() && times.peekFirst().isBefore(cutoff)) {
			times.pollFirst();
		}
	}
}
