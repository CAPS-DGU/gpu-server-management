package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.service.ImageService;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSettings;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.UpdateInstanceSettingsRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceSettingRepository;
import CAPS.CAPS_GPU_Server_Manage.storage.domain.HomeVolume;
import CAPS.CAPS_GPU_Server_Manage.storage.repository.HomeVolumeRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.SshKey;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 인스턴스 설정(메모, 삭제 방지, 자동 중지, JupyterLab, 접속에 쓸 SSH 키). 접속 이름마다 하나라서 그 이름의 어느 인스턴스로 요청해도 같은 설정을 바꾼다.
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
	private final SshKeyRepository sshKeyRepository;
	private final ImageService imageService;
	private final Clock clock;

	/** 이 인스턴스의 설정. 홈을 지웠거나 지우는 중이면 null */
	@Transactional(readOnly = true)
	public InstanceSettings of(Instance instance) {
		HomeVolume home = liveHome(instance.getSshUsername());
		if (home == null) {
			return null;
		}
		return InstanceSettings.of(settingRepository.findById(instance.getSshUsername()).orElse(null),
				instance.getTier().getRunTimeLimitHours(), home);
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
		HomeVolume home = liveHome(name);
		if (home == null) {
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
		if (request.jupyter() != null && request.jupyter() != setting.isJupyter()) {
			if (homeRepository.hasActiveInstance(name)) {
				throw new ApiException(ErrorCode.INVALID_INSTANCE_STATE, "인스턴스를 중지한 뒤에 변경할 수 있습니다.");
			}
			setting.changeJupyter(request.jupyter());
		}
		if (request.imageId() != null) {
			// 마지막으로 실행한 이미지를 고르면 선택을 없앤다
			Long wanted = request.imageId().equals(instance.getImage().getId()) ? null : request.imageId();
			if (!java.util.Objects.equals(wanted, setting.getImageId())) {
				if (homeRepository.hasActiveInstance(name)) {
					throw new ApiException(ErrorCode.INVALID_INSTANCE_STATE, "인스턴스를 중지한 뒤에 변경할 수 있습니다.");
				}
				if (wanted != null && imageService.findById(wanted).filter(Image::isEnabled).isEmpty()) {
					throw new ApiException(ErrorCode.VALIDATION_FAILED, "선택할 수 없는 이미지입니다.");
				}
				setting.changeImage(wanted);
			}
		}
		if (request.resetSystem() != null && request.resetSystem() != home.isSystemReset()) {
			if (!home.isSystemKept()) {
				throw new ApiException(ErrorCode.INVALID_INSTANCE_STATE, "이 인스턴스는 시스템 변경 내용을 보존하지 않습니다.");
			}
			home.requestSystemReset(request.resetSystem());
			log.info("시스템 초기화 {} name={} userId={}", request.resetSystem() ? "요청" : "취소", name, userId);
		}
		if (request.env() != null) {
			Map<String, String> wanted = checkedEnv(request.env());
			if (!wanted.equals(setting.getEnv())) {
				if (homeRepository.hasActiveInstance(name)) {
					throw new ApiException(ErrorCode.INVALID_INSTANCE_STATE, "인스턴스를 중지한 뒤에 변경할 수 있습니다.");
				}
				setting.changeEnv(wanted);
				// 값은 기록하지 않는다
				log.info("환경 변수 변경 name={} count={} userId={}", name, wanted.size(), userId);
			}
		}
		if (request.payPersonal() != null) {
			setting.changePayPersonal(request.payPersonal());
		}
		changeKeys(userId, setting, request);
		settingRepository.save(setting);
		log.info("인스턴스 설정 변경 name={} deleteProtected={} autoStopHours={} jupyter={} restrictKeys={} userId={}", name,
				setting.isDeleteProtected(), setting.getAutoStopHours(), setting.isJupyter(), setting.isRestrictKeys(), userId);
		return InstanceSettings.of(setting, instance.getTier().getRunTimeLimitHours(), home);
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

	/** 접속에 쓸 키: 모든 키로 되돌리거나, 고른 키로만. 고른 키는 내 키여야 하고 하나 이상이어야 한다 */
	private void changeKeys(Long userId, InstanceSetting setting, UpdateInstanceSettingsRequest request) {
		if (Boolean.TRUE.equals(request.allSshKeys())) {
			if (request.sshKeyIds() != null) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "모든 키와 고른 키를 함께 보낼 수 없습니다.");
			}
			setting.allowAllKeys();
			return;
		}
		if (request.sshKeyIds() == null) {
			return;
		}
		Set<Long> wanted = new java.util.LinkedHashSet<>(request.sshKeyIds());
		wanted.remove(null);
		if (wanted.isEmpty()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "SSH 키를 하나 이상 골라 주세요.");
		}
		Set<Long> mine = sshKeyRepository.findByUserIdOrderByIdAsc(userId).stream().map(SshKey::getId)
				.collect(Collectors.toSet());
		if (!mine.containsAll(wanted)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "등록한 SSH 키 중에서 골라 주세요.");
		}
		setting.allowOnly(wanted);
	}

	private static final java.util.regex.Pattern ENV_NAME = java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");

	/** 플랫폼이 정하는 이름. Runner가 거부하는 이름(GPU 한도, 라이브러리 주입, 분산 학습 포트)과 셸·홈·JupyterLab에 쓰는 이름이다 */
	private static final List<String> ENV_RESERVED_PREFIXES = List.of("CUDA_DEVICE_", "CUDA_MODULE_LOADING", "CUDA_VISIBLE_DEVICES",
			"GPU_CORE_UTILIZATION_POLICY", "ACTIVE_OOM_KILLER", "LD_", "NVIDIA_", "PYTORCH_CUDA_ALLOC_CONF", "PYTORCH_ALLOC_CONF",
			"MASTER_ADDR", "MASTER_PORT", "LIBCUDA_", "TFX_", "JUPYTER_TOKEN");
	private static final Set<String> ENV_RESERVED_NAMES = Set.of("PATH", "HOME", "USER", "LOGNAME", "SHELL", "HOSTNAME", "PWD",
			"OLDPWD", "SHLVL", "TERM", "_");
	private static final int ENV_VALUE_MAX = 1000;

	/** 환경 변수 검사: 이름의 모양과 중복, 플랫폼이 정하는 이름, 값의 길이와 쓸 수 없는 문자 */
	private Map<String, String> checkedEnv(List<InstanceSettings.EnvVar> env) {
		Map<String, String> result = new LinkedHashMap<>();
		for (InstanceSettings.EnvVar entry : env) {
			String key = entry == null || entry.name() == null ? "" : entry.name().strip();
			String value = entry == null || entry.value() == null ? "" : entry.value();
			if (!ENV_NAME.matcher(key).matches()) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED,
						"환경 변수 이름은 영문자나 밑줄로 시작하고 영문자, 숫자, 밑줄만 쓸 수 있습니다(64자 이하): " + key);
			}
			if (ENV_RESERVED_NAMES.contains(key) || ENV_RESERVED_PREFIXES.stream().anyMatch(key::startsWith)) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "플랫폼이 정하는 이름이라 쓸 수 없습니다: " + key);
			}
			if (result.containsKey(key)) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 이름이 두 번 있습니다: " + key);
			}
			if (value.length() > ENV_VALUE_MAX) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "값은 %d자 이하여야 합니다: %s".formatted(ENV_VALUE_MAX, key));
			}
			if (value.chars().anyMatch(ch -> ch == '"' || Character.isISOControl(ch))) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "값에 줄바꿈과 큰따옴표는 쓸 수 없습니다: " + key);
			}
			result.put(key, value);
		}
		return result;
	}

	/** 이 이름의 인스턴스를 시작할 때 넣을 환경 변수. 없으면 빈 맵 */
	@Transactional(readOnly = true)
	public Map<String, String> envOf(String sshUsername) {
		return settingRepository.findById(sshUsername).map(setting -> Map.copyOf(setting.getEnv())).orElse(Map.of());
	}

	/** 목록에서 바로 시작할 때 쓸, 설정에서 고른 이미지. 고르지 않았으면 null */
	public Long nextImageId(String sshUsername) {
		return settingRepository.findById(sshUsername).map(InstanceSetting::getImageId).orElse(null);
	}

	/** 이 이름으로 인스턴스를 시작했다. 설정에서 고른 이미지는 쓰였거나 다른 이미지로 대체됐으므로 비운다 */
	@Transactional
	public void imageStarted(String sshUsername) {
		settingRepository.findById(sshUsername).filter(setting -> setting.getImageId() != null)
				.ifPresent(setting -> setting.changeImage(null));
	}

	/** 이 이름의 인스턴스는 연구실 크레딧을 쓸 수 있어도 사용자 자신의 크레딧에서 내는지(설정이 없으면 아니다) */
	@Transactional(readOnly = true)
	public boolean paysPersonal(String sshUsername) {
		return settingRepository.findById(sshUsername).map(InstanceSetting::isPayPersonal).orElse(false);
	}

	/** 인스턴스를 만들면서 누가 낼지 골랐다. 그 이름의 설정으로 남겨, 다시 시작할 때도 같게 한다. 홈을 준비한 뒤에 호출한다 */
	@Transactional
	public void payerChosen(String sshUsername, boolean personal) {
		InstanceSetting setting = settingRepository.findById(sshUsername).orElseGet(() -> InstanceSetting.of(sshUsername));
		if (setting.isPayPersonal() != personal) {
			setting.changePayPersonal(personal);
			settingRepository.save(setting);
		}
	}

	/** 새 인스턴스를 이 이름으로 시작할 때 JupyterLab을 켤지(설정이 없으면 켠다) */
	@Transactional(readOnly = true)
	public boolean jupyterWanted(String sshUsername) {
		return settingRepository.findById(sshUsername).map(InstanceSetting::isJupyter).orElse(true);
	}

	/**
	 * 인스턴스마다 접속에 쓸 수 있는 공개 키(인스턴스 id → 키). 사용 기간이 남은 키 중에서, 설정에서 키를 골랐으면 그 키만이다.
	 * SSH 게이트웨이와 Runner에 내주는 목록을 여기서 만든다.
	 */
	@Transactional(readOnly = true)
	public Map<Long, List<String>> publicKeysOf(Collection<Instance> instances) {
		Map<Long, List<SshKey>> byUser = sshKeyRepository
				.findUsableByUserIdIn(instances.stream().map(i -> i.getUser().getId()).distinct().toList(), clock.instant())
				.stream().collect(Collectors.groupingBy(SshKey::getUserId));
		Map<String, Set<Long>> chosen = settingRepository
				.findAllById(instances.stream().map(Instance::getSshUsername).distinct().toList()).stream()
				.filter(InstanceSetting::isRestrictKeys)
				.collect(Collectors.toMap(InstanceSetting::getSshUsername, InstanceSetting::getKeyIds));
		Map<Long, List<String>> result = new LinkedHashMap<>();
		for (Instance instance : instances) {
			Set<Long> only = chosen.get(instance.getSshUsername());
			result.put(instance.getId(), byUser.getOrDefault(instance.getUser().getId(), List.of()).stream()
					.filter(key -> only == null || only.contains(key.getId()))
					.map(SshKey::getPublicKey).toList());
		}
		return result;
	}

	private HomeVolume liveHome(String sshUsername) {
		return homeRepository.findById(sshUsername)
				.filter(home -> !home.isDeleted() && home.getDeleteRequestedAt() == null)
				.orElse(null);
	}
}
