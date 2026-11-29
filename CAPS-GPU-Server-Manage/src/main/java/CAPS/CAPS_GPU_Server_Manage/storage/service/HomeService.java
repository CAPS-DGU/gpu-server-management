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
	private final AppProperties properties;
	private final Clock clock;

	/** 인스턴스를 만들 때 호출한다. 홈이 없으면 만들고, 있으면 크기를 키우고 삭제 요청을 취소한다. */
	@Transactional
	public void prepareFor(User user, String sshUsername, int diskQuotaGb) {
		Instant now = clock.instant();
		homeRepository.findWithLockBySshUsername(sshUsername).ifPresentOrElse(
				home -> home.reuse(diskQuotaGb, now),
				() -> homeRepository.save(HomeVolume.of(user, sshUsername, diskQuotaGb, now)));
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
			home.markDeleted(clock.instant());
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
	 * 실제 삭제는 다음 동기화에서 Runner가 한다.
	 */
	@Transactional
	public HomeResponse requestDelete(Long actorId, boolean admin, String sshUsername) {
		HomeVolume home = homeRepository.findWithLockBySshUsername(sshUsername)
				.filter(h -> !h.isDeleted() && (admin || h.getUser().getId().equals(actorId)))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "홈을 찾을 수 없습니다."));
		if (homeRepository.hasActiveInstance(sshUsername)) {
			throw new ApiException(ErrorCode.HOME_IN_USE);
		}
		home.requestDelete(clock.instant());
		log.info("홈 삭제 요청 home={} actorId={} admin={}", sshUsername, actorId, admin);
		return toResponse(home, admin);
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
		return HomeResponse.of(home, inUse, inUse ? null : base.plus(retention()), withOwner);
	}
}
