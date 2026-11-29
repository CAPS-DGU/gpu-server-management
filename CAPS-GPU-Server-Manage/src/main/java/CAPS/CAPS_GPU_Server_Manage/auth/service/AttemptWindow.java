package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 키(IP, 학번)마다 최근 일정 시간 동안의 횟수를 센다. 가입 신청 횟수와 비밀번호를 틀린 횟수를 세는 데 사용한다.
 * 시간이 지난 기록은 셀 때와 정리할 때 삭제한다.
 * 메모리에만 저장하므로 백엔드를 재시작하면 초기화되고, 백엔드가 여러 대면 백엔드마다 따로 센다.
 */
final class AttemptWindow {

	private final Duration window;
	private final Map<String, Deque<Instant>> timesByKey = new ConcurrentHashMap<>();

	AttemptWindow(Duration window) {
		this.window = window;
	}

	/**
	 * 키의 최근 횟수가 한도보다 적으면 이번 시도를 세고 true를 반환한다. 한도에 도달했으면 세지 않고 false를 반환한다.
	 * 확인과 횟수 증가를 한 번에 처리하므로, 같은 키로 동시에 들어온 요청이 한도를 넘어 통과하지 못한다.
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

	/** 최근(기간 안) 횟수 */
	int count(String key, Instant now) {
		Deque<Instant> times = timesByKey.get(key);
		if (times == null) {
			return 0;
		}
		Instant cutoff = now.minus(window);
		synchronized (times) {
			return (int) times.stream().filter(t -> t.isAfter(cutoff)).count();
		}
	}

	/** 가장 나중에 센 시도 하나를 되돌린다. */
	void removeLast(String key) {
		timesByKey.computeIfPresent(key, (unused, times) -> {
			times.pollLast();
			return times.isEmpty() ? null : times;
		});
	}

	/** 키의 기록을 모두 삭제한다. */
	void clear(String key) {
		timesByKey.remove(key);
	}

	/** 시간이 지난 기록을 정리한다. 다시 요청이 들어오지 않는 키가 메모리에 남지 않도록 주기적으로 호출한다. */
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
