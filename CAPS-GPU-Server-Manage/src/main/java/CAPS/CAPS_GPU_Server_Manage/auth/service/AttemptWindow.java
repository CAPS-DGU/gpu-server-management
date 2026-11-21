package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 키(IP, 학번)마다 최근 일정 시간 동안의 횟수를 센다. 가입 요청 수와 비밀번호를 틀린 횟수를 세는 데 쓴다.
 * 시간이 지난 기록은 셀 때와 치울 때 버린다.
 * 메모리에만 두므로 서버를 다시 띄우면 초기화되고, 서버가 여러 대면 대마다 따로 센다.
 */
final class AttemptWindow {

	private final Duration window;
	private final Map<String, Deque<Instant>> timesByKey = new ConcurrentHashMap<>();

	AttemptWindow(Duration window) {
		this.window = window;
	}

	/**
	 * 그 키의 최근 횟수가 한도보다 적으면 이번 것을 세고 true를 돌려준다. 한도에 닿았으면 세지 않고 false다.
	 * 확인과 세기를 한 번에 하므로, 같은 키로 동시에 온 요청이 한도를 넘겨 지나가지 못한다.
	 */
	boolean tryAdd(String key, int max, Instant now) {
		Instant cutoff = now.minus(window);
		boolean[] added = { false };
		timesByKey.compute(key, (unused, times) -> {
			Deque<Instant> recent = times == null ? new ArrayDeque<>() : times;
			dropOlderThan(recent, cutoff);
			if (recent.size() < max) {
				recent.addLast(now);
				added[0] = true;
			}
			return recent.isEmpty() ? null : recent;
		});
		return added[0];
	}

	/** 가장 나중에 센 것 하나를 되돌린다. */
	void removeLast(String key) {
		timesByKey.computeIfPresent(key, (unused, times) -> {
			times.pollLast();
			return times.isEmpty() ? null : times;
		});
	}

	/** 그 키의 기록을 모두 지운다. */
	void clear(String key) {
		timesByKey.remove(key);
	}

	/** 시간이 지난 기록을 치운다. 다시 오지 않는 키가 메모리에 남지 않게 주기적으로 부른다. */
	void cleanUp(Instant now) {
		Instant cutoff = now.minus(window);
		timesByKey.forEach((key, unused) -> timesByKey.computeIfPresent(key, (same, times) -> {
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
