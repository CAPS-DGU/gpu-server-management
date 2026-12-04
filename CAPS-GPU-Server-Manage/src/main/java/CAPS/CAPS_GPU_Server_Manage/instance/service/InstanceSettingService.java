package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSettings;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.UpdateInstanceSettingsRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceSettingRepository;
import CAPS.CAPS_GPU_Server_Manage.storage.domain.HomeVolume;
import CAPS.CAPS_GPU_Server_Manage.storage.repository.HomeVolumeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 인스턴스 설정(메모, 삭제 방지, 자동 중지). 접속 이름마다 하나라서 그 이름의 어느 인스턴스로 요청해도 같은 설정을 바꾼다.
 * 홈을 지웠거나 지우는 중인 이름에는 설정이 없다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceSettingService {

	private final InstanceSettingRepository settingRepository;
	private final InstanceRepository instanceRepository;
	private final HomeVolumeRepository homeRepository;
	private final RunTimeLimitService runTimeLimitService;
	private final Clock clock;

	/** 이 인스턴스의 설정. 홈을 지웠거나 지우는 중이면 null */
	@Transactional(readOnly = true)
	public InstanceSettings of(Instance instance) {
		if (liveHome(instance.getSshUsername()) == null) {
			return null;
		}
		return InstanceSettings.of(settingRepository.findById(instance.getSshUsername()).orElse(null),
				instance.getTier().getRunTimeLimitHours());
	}

	/** 목록에 보일 메모. 없으면 null */
	@Transactional(readOnly = true)
	public String memo(String sshUsername) {
		return settingRepository.findById(sshUsername).map(InstanceSetting::getMemo).orElse(null);
	}

	/** 보낸 필드만 바꾼다. 자기 인스턴스가 아니면 404 */
	@Transactional
	public InstanceSettings update(Long userId, Long instanceId, UpdateInstanceSettingsRequest request) {
		Instance instance = instanceRepository.findWithLockById(instanceId)
				.filter(found -> found.isOwnedBy(userId))
				.orElseThrow(InstanceQueryService::notFound);
		String name = instance.getSshUsername();
		if (liveHome(name) == null) {
			throw new ApiException(ErrorCode.NOT_FOUND, "삭제한 인스턴스입니다.");
		}
		InstanceSetting setting = settingRepository.findById(name).orElseGet(() -> InstanceSetting.of(name));
		if (request.memo() != null) {
			setting.changeMemo(request.memo().isBlank() ? null : request.memo().strip());
		}
		if (request.deleteProtected() != null) {
			setting.changeDeleteProtected(request.deleteProtected());
		}
		if (request.autoStopHours() != null) {
			Integer hours = request.autoStopHours() <= 0 ? null : request.autoStopHours();
			checkAutoStop(instance, hours);
			if (!java.util.Objects.equals(hours, setting.getAutoStopHours())) {
				setting.changeAutoStopHours(hours);
				// 중지 시각이 바뀌므로 예고를 다시 보낼 수 있게 한다
				instance.clearRunLimitWarned();
			}
		}
		settingRepository.save(setting);
		log.info("인스턴스 설정 변경 name={} deleteProtected={} autoStopHours={} userId={}", name, setting.isDeleteProtected(),
				setting.getAutoStopHours(), userId);
		return InstanceSettings.of(setting, instance.getTier().getRunTimeLimitHours());
	}

	/** 자동 중지 시간은 선택지의 실행 시간 제한 이하이고, 실행 중이면 그 시각이 아직 지나지 않았어야 한다 */
	private void checkAutoStop(Instance instance, Integer hours) {
		if (hours == null) {
			return;
		}
		Integer limit = instance.getTier().getRunTimeLimitHours();
		if (limit != null && hours > limit) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED,
					"자동 중지 시간은 실행 시간 제한(%d시간) 이하여야 합니다.".formatted(limit));
		}
		if (instance.getStatus() == InstanceStatus.RUNNING) {
			Instant now = clock.instant();
			Instant stopsAt = runTimeLimitService.stopsAt(instance, hours, now);
			if (stopsAt != null && !stopsAt.isAfter(now)) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "이미 그보다 오래 실행했습니다. 더 긴 시간을 입력해 주세요.");
			}
		}
	}

	private HomeVolume liveHome(String sshUsername) {
		return homeRepository.findById(sshUsername)
				.filter(home -> !home.isDeleted() && home.getDeleteRequestedAt() == null)
				.orElse(null);
	}
}
