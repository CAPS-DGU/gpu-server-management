package CAPS.CAPS_GPU_Server_Manage.outage.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import CAPS.CAPS_GPU_Server_Manage.outage.domain.ServiceRun;
import CAPS.CAPS_GPU_Server_Manage.outage.repository.ServiceRunRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * 백엔드 실행 기록. 준비가 끝나면 실행 한 줄을 만들고 30초마다 살아 있다고 남기며, 정상 종료할 때 종료 시각을 남긴다.
 * 시작 시각(startedAt)은 장비 보고 끊김 감시의 시작 유예와 끊김 원인(BACKEND_RESTART) 판정에 사용한다.
 */
@Slf4j
@Component
public class ServiceRunTracker {

	private final ServiceRunRepository repository;
	private final TransactionTemplate transaction;
	private final Clock clock;
	private final Instant startedAt;
	/** 이전 실행이 끝난 시각(정상 종료 시각, 없으면 마지막으로 살아 있던 시각). 첫 실행이면 null */
	private final Instant previousEnd;
	private volatile Long runId;

	public ServiceRunTracker(ServiceRunRepository repository, TransactionTemplate transaction, Clock clock) {
		this.repository = repository;
		this.transaction = transaction;
		this.clock = clock;
		this.startedAt = clock.instant();
		this.previousEnd = transaction.execute(status -> repository.findTopByOrderByIdDesc().map(ServiceRun::lastSeen).orElse(null));
	}

	/** 이 백엔드 프로세스가 시작한 시각 */
	public Instant startedAt() {
		return startedAt;
	}

	/** 이전 백엔드 실행이 끝난 시각. 첫 실행이면 null */
	public Instant previousEnd() {
		return previousEnd;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void start() {
		ServiceRun run = transaction.execute(status -> repository.save(ServiceRun.start(startedAt)));
		runId = run.getId();
		log.info("백엔드 실행 기록 runId={}", runId);
	}

	@Scheduled(fixedDelay = 30 * 1000, initialDelay = 30 * 1000)
	public void alive() {
		Long id = runId;
		if (id != null) {
			transaction.executeWithoutResult(status -> repository.touch(id, clock.instant()));
		}
	}

	@PreDestroy
	public void stop() {
		Long id = runId;
		if (id == null) {
			return;
		}
		try {
			transaction.executeWithoutResult(status -> repository.stop(id, clock.instant()));
		} catch (RuntimeException e) {
			// 종료 중에 DB가 먼저 닫혔다. 마지막 alive 시각이 남아 있다
			log.warn("백엔드 종료 시각을 남기지 못함 runId={}", id, e);
		}
	}
}
