package CAPS.CAPS_GPU_Server_Manage.setting.service;

import java.time.Clock;
import java.time.Duration;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.setting.domain.AppSetting;
import CAPS.CAPS_GPU_Server_Manage.setting.dto.AdminSettings;
import CAPS.CAPS_GPU_Server_Manage.setting.repository.AppSettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 관리자가 화면에서 바꾸는 설정 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SettingService {

	static final String RUN_TIME_LIMIT_HOURS = "run-time-limit-hours";
	static final String RUN_TIME_WARNING_MINUTES = "run-time-warning-minutes";

	private final AppSettingRepository repository;
	private final Clock clock;

	@Transactional(readOnly = true)
	public AdminSettings get() {
		return new AdminSettings(intOf(RUN_TIME_LIMIT_HOURS, 4), intOf(RUN_TIME_WARNING_MINUTES, 30));
	}

	@Transactional
	public AdminSettings put(Long adminId, AdminSettings settings) {
		set(RUN_TIME_LIMIT_HOURS, settings.runTimeLimitHours(), adminId);
		set(RUN_TIME_WARNING_MINUTES, settings.runTimeWarningMinutes(), adminId);
		log.info("설정 변경 runTimeLimitHours={} runTimeWarningMinutes={} adminId={}", settings.runTimeLimitHours(),
				settings.runTimeWarningMinutes(), adminId);
		return get();
	}

	/** 카드를 나눠 쓰는 사양의 실행 시간 상한. 0이면 null(끔) */
	@Transactional(readOnly = true)
	public Duration runTimeLimit() {
		int hours = intOf(RUN_TIME_LIMIT_HOURS, 4);
		return hours <= 0 ? null : Duration.ofHours(hours);
	}

	@Transactional(readOnly = true)
	public Duration runTimeWarning() {
		return Duration.ofMinutes(Math.max(intOf(RUN_TIME_WARNING_MINUTES, 30), 0));
	}

	private int intOf(String key, int fallback) {
		return repository.findById(key).map(s -> {
			try {
				return Integer.parseInt(s.getValue().strip());
			} catch (NumberFormatException e) {
				return fallback;
			}
		}).orElse(fallback);
	}

	private void set(String key, int value, Long adminId) {
		repository.findById(key).ifPresentOrElse(s -> s.change(String.valueOf(value), adminId, clock.instant()),
				() -> repository.save(AppSetting.of(key, String.valueOf(value), adminId, clock.instant())));
	}
}
