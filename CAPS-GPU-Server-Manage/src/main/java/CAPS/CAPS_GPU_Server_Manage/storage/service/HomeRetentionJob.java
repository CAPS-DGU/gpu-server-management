package CAPS.CAPS_GPU_Server_Manage.storage.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 보존 기간(app.storage.home-retention-days)이 지난 홈에 삭제를 요청한다. 한 시간마다 돈다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class HomeRetentionJob {

	private final HomeService homeService;

	@Scheduled(fixedDelay = 60 * 60 * 1000, initialDelay = 60 * 1000)
	public void run() {
		try {
			homeService.expire();
		} catch (RuntimeException e) {
			log.error("홈 보존 기간 처리 실패", e);
		}
	}
}
