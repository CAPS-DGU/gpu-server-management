package CAPS.CAPS_GPU_Server_Manage.storage.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceSettingRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.SystemOutcome;
import CAPS.CAPS_GPU_Server_Manage.storage.domain.HomeVolume;
import CAPS.CAPS_GPU_Server_Manage.storage.dto.HomeResponse;
import CAPS.CAPS_GPU_Server_Manage.storage.repository.HomeVolumeRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 사용자 홈의 기록. 홈 이미지는 NAS에 있고 Runner가 만들고 지운다. 여기서는 크기, 사용량, 삭제 요청을 관리한다.
 * 홈을 쓰는 활성 인스턴스가 있는 동안에는 지우지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HomeService {

	private final HomeVolumeRepository homeRepository;
	private final InstanceSettingRepository settingRepository;
	private final InstanceRepository instanceRepository;
	private final AppProperties properties;
	private final Clock clock;

	/**
	 * 인스턴스를 만들 때 호출한다. 홈이 없으면 만들고, 있으면 크기를 키우고 삭제 요청을 취소한다.
	 * 삭제한 계정의 홈이 같은 이름으로 아직 지워지지 않았으면(같은 학번으로 계정을 다시 만든 직후) 409 HOME_BEING_DELETED다.
	 * 삭제 요청을 취소해 이어받으면 삭제한 계정의 파일이 새 계정에 넘어가기 때문이다.
	 */
	@Transactional
	public boolean prepareFor(User user, String sshUsername, int diskQuotaGb) {
		Instant now = clock.instant();
		return homeRepository.findWithLockBySshUsername(sshUsername).map(
				home -> {
					if (home.getUser() == null) {
						throw new ApiException(ErrorCode.HOME_BEING_DELETED);
					}
					home.reuse(diskQuotaGb, now);
					return home.isSystemReset();
				})
				.orElseGet(() -> {
					homeRepository.save(HomeVolume.of(user, sshUsername, diskQuotaGb, now));
					return false;
				});
	}

	/**
	 * Runner가 상태 보고와 함께 알린 시스템 변경 내용의 결과를 홈에 적는다.
	 * 시작할 때의 보고면 보존 대상임을 적고, 초기화를 요청해 둔 채로 시작했으면 요청과 저장 기록을 지운다. `SAVED`면 크기와 시각을 적는다.
	 */
	@Transactional
	public void recordSystem(String sshUsername, SystemOutcome outcome, boolean reset, Long bytes, Instant at) {
		homeRepository.findWithLockBySshUsername(sshUsername).filter(home -> !home.isDeleted()).ifPresent(home -> {
			if (outcome.atStart()) {
				home.systemStarted(reset);
			} else if (outcome == SystemOutcome.SAVED) {
				home.systemSaved(bytes == null ? 0 : bytes, at);
			}
		});
	}

	/** Runner가 하트비트로 알린 사용량 */
	@Transactional
	public void recordUsage(String sshUsername, Integer usedMib, Integer totalMib) {
		homeRepository.findById(sshUsername).ifPresent(home -> home.recordUsage(usedMib, totalMib, clock.instant()));
	}

	/** Runner에 보낼 삭제 목록 */
	@Transactional(readOnly = true)
	public List<String> namesToDelete() {
		return homeRepository.findNamesToDelete();
	}

	/**
	 * Runner가 홈 이미지를 지웠다. 그사이 같은 이름으로 인스턴스를 다시 만들었으면(삭제 요청이 취소됐거나 활성 인스턴스가 있으면) 기록하지 않는다.
	 */
	@Transactional
	public void markDeleted(String sshUsername) {
		homeRepository.findWithLockBySshUsername(sshUsername).ifPresent(home -> {
			if (home.getDeleteRequestedAt() == null || home.isDeleted() || homeRepository.hasActiveInstance(sshUsername)) {
				log.warn("홈 삭제 보고를 반영하지 않음 home={} deleteRequestedAt={}", sshUsername, home.getDeleteRequestedAt());
				return;
			}
			if (home.getUser() == null) {
				// 삭제한 계정의 홈: 이미지가 지워졌으므로 행도 지운다. 같은 이름을 다시 쓸 수 있게 된다
				homeRepository.delete(home);
				log.info("삭제한 계정의 홈 삭제 home={}", sshUsername);
				return;
			}
			home.markDeleted(clock.instant());
			// 같은 이름으로 다시 만들면 새 인스턴스다: 메모, 삭제 방지, 자동 중지도 처음부터다
			settingRepository.findById(sshUsername).ifPresent(settingRepository::delete);
			log.info("홈 삭제 home={} userId={}", sshUsername, home.getUser().getId());
		});
	}

	/** 내 홈 목록 */
	@Transactional(readOnly = true)
	public List<HomeResponse> listMine(Long userId) {
		return homeRepository.findLiveByUserId(userId).stream().map(home -> toResponse(home, false)).toList();
	}

	/** 모든 홈 목록(관리자) */
	@Transactional(readOnly = true)
	public List<HomeResponse> listAll() {
		return homeRepository.findLiveWithUser().stream().map(home -> toResponse(home, true)).toList();
	}

	/**
	 * 홈 삭제를 요청한다. 소유자 본인이거나 관리자여야 한다. 쓰는 활성 인스턴스가 있으면 409 HOME_IN_USE다.
	 * 소유자가 인스턴스 설정에서 삭제 방지를 켰으면 소유자의 요청은 409 DELETE_PROTECTED다(실수로 지우는 일을 막는 설정이라 관리자의 삭제와 보존 기간은 막지 않는다).
	 * 실제 삭제는 다음 동기화에서 Runner가 한다.
	 */
	@Transactional
	public HomeResponse requestDelete(Long actorId, boolean admin, String sshUsername) {
		HomeVolume home = homeRepository.findWithLockBySshUsername(sshUsername)
				.filter(h -> !h.isDeleted() && (admin || (h.getUser() != null && h.getUser().getId().equals(actorId))))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "홈을 찾을 수 없습니다."));
		if (homeRepository.hasActiveInstance(sshUsername)) {
			throw new ApiException(ErrorCode.HOME_IN_USE);
		}
		if (!admin && deleteProtected(sshUsername)) {
			throw new ApiException(ErrorCode.DELETE_PROTECTED);
		}
		home.requestDelete(clock.instant());
		log.info("홈 삭제 요청 home={} actorId={} admin={}", sshUsername, actorId, admin);
		return toResponse(home, admin);
	}

	/**
	 * 계정을 삭제할 때 호출한다(활성 인스턴스가 없는 계정에서만). 남아 있는 홈은 삭제를 요청하고 소유자를 비운다.
	 * NAS의 이미지는 Runner가 다음 동기화에서 지우고, 그 보고를 받으면 행도 지운다(markDeleted). 이미 지운 홈의 행은 바로 지운다.
	 * 삭제를 요청한 홈의 수를 반환한다.
	 */
	@Transactional
	public int releaseOf(Long userId) {
		Instant now = clock.instant();
		int requested = 0;
		for (HomeVolume home : homeRepository.findAllByUserId(userId)) {
			if (home.isDeleted()) {
				homeRepository.delete(home);
				continue;
			}
			home.release(now);
			requested++;
		}
		if (requested > 0) {
			log.info("삭제하는 계정의 홈 삭제 요청 userId={} count={}", userId, requested);
		}
		return requested;
	}

	/** 보존 기간이 지난 홈에 삭제를 요청한다. HomeRetentionJob이 호출한다. */
	@Transactional
	public int expire() {
		Instant now = clock.instant();
		List<HomeVolume> expired = homeRepository.findExpired(now.minus(retention()));
		expired.forEach(home -> home.requestDelete(now));
		if (!expired.isEmpty()) {
			log.info("보존 기간이 지난 홈 삭제 요청 count={}", expired.size());
		}
		return expired.size();
	}

	private Duration retention() {
		return Duration.ofDays(properties.storage().homeRetentionDays());
	}

	private HomeResponse toResponse(HomeVolume home, boolean withOwner) {
		Instant base = home.getLastUsedAt() != null ? home.getLastUsedAt() : home.getCreatedAt();
		boolean inUse = homeRepository.hasActiveInstance(home.getSshUsername());
		return HomeResponse.of(home, inUse, inUse ? null : base.plus(retention()), deleteProtected(home.getSshUsername()),
				instanceRepository.findLatestIdBySshUsername(home.getSshUsername()), withOwner);
	}

	private boolean deleteProtected(String sshUsername) {
		return settingRepository.findById(sshUsername).map(InstanceSetting::isDeleteProtected).orElse(false);
	}
}
