package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * SSH 키의 사용 기간 알림. 끝나기 7일 전에 한 번, 끝났을 때 한 번 키의 주인에게 알린다.
 * 접속을 막는 일은 이 작업이 하지 않는다. Runner와 SSH 게이트웨이에 키를 내줄 때 기간이 끝난 키를 빼므로
 * 기간이 끝나면 다음 동기화부터 그 키가 접속에 쓰이지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SshKeyExpiryJob {

	static final Duration WARN_BEFORE = Duration.ofDays(7);

	private final SshKeyRepository sshKeyRepository;
	private final UserRepository userRepository;
	private final EventService eventService;
	private final TransactionTemplate transaction;
	private final Clock clock;

	@Scheduled(fixedDelay = 60 * 60 * 1000, initialDelay = 2 * 60 * 1000)
	public void run() {
		Instant now = clock.instant();
		List<Long> expired = transaction
				.execute(status -> sshKeyRepository.findExpiredToNotify(now).stream().map(SshKey::getId).toList());
		List<Long> expiring = transaction.execute(status -> sshKeyRepository
				.findExpiringToWarn(now, now.plus(WARN_BEFORE)).stream().map(SshKey::getId).toList());
		for (Long id : expired) {
			each(id, now, true);
		}
		for (Long id : expiring) {
			each(id, now, false);
		}
	}

	private void each(Long keyId, Instant now, boolean expired) {
		try {
			transaction.executeWithoutResult(status -> notify(keyId, now, expired));
		} catch (RuntimeException e) {
			log.warn("SSH 키 사용 기간 알림 실패 keyId={}", keyId, e);
		}
	}

	void notify(Long keyId, Instant now, boolean expired) {
		SshKey key = sshKeyRepository.findById(keyId).orElse(null);
		User user = key == null ? null : userRepository.findById(key.getUserId()).orElse(null);
		if (user == null || key.getExpiresAt() == null) {
			return;
		}
		if (expired) {
			if (key.getExpiryNotifiedAt() != null || !key.isExpired(now)) {
				return;
			}
			key.markExpiryNotified(now);
			boolean anyLeft = sshKeyRepository.countUsable(user.getId(), now) > 0;
			eventService.recordSshKeyExpired(user, key.getId(), key.getExpiresAt(), anyLeft);
			log.info("SSH 키 사용 기간 끝 userId={} keyId={}", user.getId(), key.getId());
			return;
		}
		if (key.getExpiryWarnedAt() != null || key.isExpired(now)) {
			return;
		}
		key.markExpiryWarned(now);
		long days = Math.max(1, Duration.between(now, key.getExpiresAt()).toDays());
		eventService.recordSshKeyExpiring(user, key.getId(), key.getExpiresAt(), days);
		log.info("SSH 키 사용 기간 예고 userId={} keyId={} days={}", user.getId(), key.getId(), days);
	}
}
