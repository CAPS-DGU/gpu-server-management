package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.setting.domain.AppSetting;
import CAPS.CAPS_GPU_Server_Manage.setting.repository.AppSettingRepository;
import CAPS.CAPS_GPU_Server_Manage.user.dto.SshKeyPolicy;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRetiredRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** SSH 키의 사용 기간 설정. 기본 60일, 0이면 기간이 없다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SshKeyPolicyService {

	static final String LIFETIME_DAYS = "ssh-key-lifetime-days";
	static final int DEFAULT_DAYS = 60;

	private final AppSettingRepository settings;
	private final SshKeyRepository sshKeyRepository;
	private final SshKeyRetiredRepository retiredRepository;
	private final Clock clock;

	@Transactional(readOnly = true)
	public SshKeyPolicy get() {
		return new SshKeyPolicy(lifetimeDays());
	}

	/** 지금 등록하는 키가 끝나는 시각. 기간이 없으면 null */
	@Transactional(readOnly = true)
	public Instant expiryFor(Instant now) {
		int days = lifetimeDays();
		return days <= 0 ? null : now.plus(Duration.ofDays(days));
	}

	/**
	 * 기간을 바꾼다. 이미 등록된 키는 늘어나지 않는다. 기간이 없던 키는 지금부터 새 기간을 받고,
	 * 새 기간보다 늦게 끝나는 키는 새 기간에 맞춘다. 0이면 모든 키의 기간과 삭제한 키의 기록을 지운다.
	 */
	@Transactional
	public SshKeyPolicy put(Long adminId, SshKeyPolicy policy) {
		Instant now = clock.instant();
		String value = String.valueOf(policy.lifetimeDays());
		settings.findById(LIFETIME_DAYS).ifPresentOrElse(s -> s.change(value, adminId, now),
				() -> settings.save(AppSetting.of(LIFETIME_DAYS, value, adminId, now)));
		int changed;
		if (policy.lifetimeDays() <= 0) {
			changed = sshKeyRepository.clearExpiry();
			retiredRepository.clear();
		} else {
			changed = sshKeyRepository.capExpiry(now.plus(Duration.ofDays(policy.lifetimeDays())));
		}
		log.info("SSH 키 사용 기간 변경 lifetimeDays={} changedKeys={} adminId={}", policy.lifetimeDays(), changed, adminId);
		return get();
	}

	private int lifetimeDays() {
		return settings.findById(LIFETIME_DAYS).map(s -> {
			try {
				return Integer.parseInt(s.getValue().strip());
			} catch (NumberFormatException e) {
				return DEFAULT_DAYS;
			}
		}).orElse(DEFAULT_DAYS);
	}
}
