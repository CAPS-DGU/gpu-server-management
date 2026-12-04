package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.credit.service.LabCreditService;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.service.ImageService;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.AdminInstanceRow;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.CreateInstanceRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.ForceStopRequest;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceDetail;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.service.TierService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 인스턴스: 생성 접수, 종료 접수, 관리자의 강제 종료 접수, 그리고 상태 전이.
 * 백엔드는 요청을 기록해 둘 뿐이고 실제 실행과 종료는 Runner가 담당한다. 결과는 Runner의 보고로 받는다.
 * 상태는 transit 한 곳에서만 바뀐다. 사용자 요청, 스케줄 작업, Runner 보고가 같은 규칙을 따른다.
 * 소유자에게 알려야 하는 경우(강제 종료, 거절, 시작 실패, 비정상 종료, 상실)에는 상태 변경과 같은 트랜잭션에서 이벤트를 남긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceService {

	/** 웹 도구 토큰의 길이. 난수 32바이트를 16진수 64자로 변환한다 */
	private static final int TOKEN_BYTES = 32;

	private static final String TIMEOUT_MESSAGE = "장비가 제한 시간 안에 응답하지 않아 인스턴스를 시작하지 못했습니다.";

	private final InstanceRepository instanceRepository;
	private final InstanceQueryService instanceQueryService;
	private final InstanceSettingService instanceSettingService;
	private final UserService userService;
	private final TierService tierService;
	private final ImageService imageService;
	private final CreditService creditService;
	private final LabCreditService labCreditService;
	private final EventService eventService;
	private final HomeService homeService;
	private final AppProperties properties;
	private final Clock clock;
	private final SecureRandom secureRandom = new SecureRandom();

	/** 전이의 결과. applied가 false면 from 상태에서 허용되지 않는 전이라 아무것도 바뀌지 않았다는 뜻이다 */
	public record Transit(Instance instance, InstanceStatus from, boolean applied) {
	}

	/**
	 * 생성 요청을 접수한다. 선택지 → 이미지 → 사용자의 동시 인스턴스 상한 → 이름 중복 → 빈 자리 → 크레딧 순서로 확인하고 REQUESTED로 저장한다.
	 * 빈 자리(같은 티어의 카드에 남은 메모리)는 요청을 받을 때 미리 확인해 바로 알려 줄 뿐이다. 실제로 배치할 수 있는지는 Runner가 판정하고, 그사이 자리가 차면 거절됨(REJECTED)으로 끝난다.
	 * 크레딧은 강제가 켜져 있을 때만 확인한다(app.credit.enforce).
	 */
	@Transactional
	public InstanceDetail create(Long userId, CreateInstanceRequest request) {
		// 같은 사용자의 요청이 동시에 와도 상한과 이름 중복 규칙이 지켜지게, 하나씩 차례로 처리한다
		User user = userService.lock(userId);
		Tier tier = tierService.findById(request.tierId())
				.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "티어를 찾을 수 없습니다."));
		if (!tier.isEnabled() || tier.getGrade() == null || !tier.getGrade().isOffered()) {
			throw new ApiException(ErrorCode.TIER_NOT_ALLOWED, "지금은 선택할 수 없는 티어입니다.");
		}
		if (user.getRole() == Role.STUDENT && !tier.isPractice()) {
			throw new ApiException(ErrorCode.TIER_NOT_ALLOWED, "수강생은 실습 티어만 선택할 수 있습니다.");
		}
		Image image = imageOf(request.imageId());

		int limit = properties.instance().maxActive().forRole(user.getRole());
		if (instanceRepository.countActiveByUserId(userId, clock.instant().minus(properties.instance().lostAfter())) >= limit) {
			throw new ApiException(ErrorCode.INSTANCE_LIMIT_EXCEEDED,
					"동시에 실행할 수 있는 인스턴스는 %d개까지입니다. 먼저 다른 인스턴스를 종료해 주세요.".formatted(limit));
		}
		if (instanceRepository.existsActiveBySshUsername(Instance.sshUsernameOf(user.getStudentNo(), request.name()))) {
			throw nameDuplicated(request.name());
		}
		if (!tierService.hasRoom(tier)) {
			// 자리가 찬 것과 서버가 점검 중인 것을 구분해 알린다
			throw new ApiException(tierService.inMaintenance(tier) ? ErrorCode.SERVER_MAINTENANCE : ErrorCode.NO_CAPACITY);
		}
		// 사용분을 낼 연구실(자신의 크레딧에서 내면 null). 연구실이 낼 차례인데 남은 크레딧이 없으면 409 LAB_CREDIT_UNAVAILABLE 예외를 던진다
		String sshUsername = Instance.sshUsernameOf(user.getStudentNo(), request.name());
		Lab paidLab = labCreditService.payerFor(user, request.payer(), instanceSettingService.paysPersonal(sshUsername),
				clock.instant());
		if (paidLab == null) {
			// 크레딧 강제가 켜져 있고 추정 잔액이 0 이하면 409 INSUFFICIENT_CREDIT 예외를 던진다
			creditService.requireCredit(user);
		}

		Instance requested = Instance.request(user, tier, image, request.name(), newToken());
		requested.payByLab(paidLab);
		if (!instanceSettingService.jupyterWanted(requested.getSshUsername())) {
			requested.disableJupyter();
		}
		Instance instance = saveUniqueName(requested);
		instanceSettingService.imageStarted(instance.getSshUsername());
		// 홈(접속 이름마다 NAS에 하나)을 준비한다. 같은 이름의 홈이 있으면 이어받고, 삭제 요청이 있었으면 취소한다
		if (homeService.prepareFor(user, instance.getSshUsername(), instance.getDiskQuotaGb())) {
			// 사용자가 시스템 초기화를 요청해 두었다: Runner가 저장해 둔 시스템 변경 내용을 지우고 시작한다
			instance.resetSystem();
		}
		if (request.payer() != null && !Boolean.TRUE.equals(request.payerOnce())) {
			// 만들면서 고른 것은 이 이름의 설정으로 남긴다(다시 시작할 때도 같다)
			instanceSettingService.payerChosen(instance.getSshUsername(), request.payer() == CAPS.CAPS_GPU_Server_Manage.credit.domain.Payer.PERSONAL);
		}
		log.info("인스턴스 생성 접수 instanceId={} userId={} tierId={} imageId={} paidLabId={}", instance.getId(), userId,
				tier.getId(), image.getId(), paidLab == null ? null : paidLab.getId());
		return instanceQueryService.toDetail(instance);
	}

	/**
	 * 종료를 접수한다. 접수(REQUESTED), 준비 중(PROVISIONING), 실행 중(RUNNING)이면 종료 중(STOPPING)으로 바꾼다. 이미 종료 중이면 그대로 두고, 끝난 인스턴스면 409를 반환한다.
	 * 다른 사용자의 인스턴스를 요청하면 인스턴스가 없을 때와 똑같이 404를 반환한다. 관리자가 다른 사용자의 인스턴스를 종료할 때는 사유를 남기는 강제 종료를 사용한다.
	 */
	@Transactional
	public InstanceSummary stop(Long userId, Long instanceId) {
		Instance instance = lock(instanceId);
		if (!instance.isOwnedBy(userId)) {
			throw InstanceQueryService.notFound();
		}
		Transit result = transit(instance, InstanceTransition.stopping(EndReason.USER_STOP, null));
		if (!result.applied() && instance.getStatus() != InstanceStatus.STOPPING) {
			throw new ApiException(ErrorCode.INVALID_INSTANCE_STATE, "이미 종료된 인스턴스입니다.");
		}
		return instanceQueryService.toSummary(instance);
	}

	/**
	 * 관리자가 사유를 입력해 요청한 종료를 접수한다. 접수, 준비 중, 실행 중 상태의 인스턴스만 강제 종료할 수 있다.
	 * 이미 종료 중이거나 끝난 인스턴스면 409를 반환한다. 소유자에게 사유와 함께 알림을 남긴다.
	 */
	@Transactional
	public AdminInstanceRow forceStop(Long adminId, Long instanceId, ForceStopRequest request) {
		Instance instance = lock(instanceId);
		Transit result = transit(instance, InstanceTransition.stopping(EndReason.ADMIN_STOP, request.reason().strip()));
		if (!result.applied()) {
			throw new ApiException(ErrorCode.INVALID_INSTANCE_STATE,
					instance.isActive() ? "이미 종료 중인 인스턴스입니다." : "이미 종료된 인스턴스입니다.");
		}
		eventService.recordInstanceForceStopped(instance, adminId);
		// 사유 내용은 로그에 남기지 않는다. 인스턴스의 end_message에 있다
		log.info("인스턴스 강제 종료 접수 instanceId={} userId={} adminId={}", instanceId, instance.getUser().getId(),
				adminId);
		return AdminInstanceRow.from(instance);
	}

	/**
	 * 모든 상태 전이가 거치는 곳. 인스턴스 행을 잠그고, 현재 상태에서 전이할 수 있는지 판정한 뒤, 상태를 바꾸고 전이에 따른 값을 함께 기록한다.
	 * 허용되지 않는 전이면 아무것도 바꾸지 않고 결과의 applied가 false다. 어떻게 응답할지는 호출한 쪽이 정한다
	 * (사용자 요청은 409 INVALID_INSTANCE_STATE로 응답한다. Runner 보고의 응답은 보고 처리를 구현할 때 정한다).
	 */
	@Transactional
	public Transit transit(Long instanceId, InstanceTransition transition) {
		return transit(lock(instanceId), transition);
	}

	/**
	 * 요청 무응답 처리 한 건. createdBefore보다 먼저 요청됐는데 아직 어느 카드에도 배치되지 않은 인스턴스를 끝낸다.
	 * 접수 상태면 시작 실패(RUNNER_TIMEOUT)로, 배치 전에 종료를 요청한 인스턴스면 그때 기록한 사유 그대로 종료됨으로 바꾼다.
	 * 실행된 적이 없으므로 과금은 없다. 잠그는 사이에 Runner의 보고가 먼저 왔으면 건드리지 않고 false를 반환한다.
	 */
	@Transactional
	public boolean expireUnanswered(Long instanceId, Instant createdBefore) {
		Instance instance = instanceRepository.findWithLockById(instanceId).orElse(null);
		if (instance == null || instance.getGpu() != null || !instance.getCreatedAt().isBefore(createdBefore)) {
			return false;
		}
		Instant now = clock.instant();
		InstanceTransition transition = instance.getStatus() == InstanceStatus.STOPPING
				? InstanceTransition.stopped(null, null, now)
				: InstanceTransition.failed(EndReason.RUNNER_TIMEOUT, TIMEOUT_MESSAGE, now);
		return transit(instance, transition).applied();
	}

	/**
	 * 삭제하는 계정의 인스턴스 기록을 모두 지운다. 활성 인스턴스가 하나라도 있으면 아무것도 지우지 않고 409 USER_IN_USE다:
	 * 컨테이너가 끝나고 사용분을 정산한 뒤에만 지울 수 있다. 이 계정의 원장과 이벤트를 지운 뒤에 호출한다. 지운 수를 반환한다.
	 */
	@Transactional
	public int deleteRecordsOf(Long userId) {
		if (!instanceRepository.findByUserIdAndStatusIn(userId, InstanceStatus.ACTIVE).isEmpty()) {
			throw new ApiException(ErrorCode.USER_IN_USE);
		}
		return instanceRepository.deleteByUserId(userId);
	}

	// ── 내부 ──

	/** 잠가 둔 인스턴스에 전이를 적용한다. 상태를 바꾸는 코드는 여기 하나뿐이다. */
	private Transit transit(Instance locked, InstanceTransition transition) {
		InstanceStatus from = locked.getStatus();
		if (!locked.apply(transition)) {
			return new Transit(locked, from, false);
		}
		if (!locked.isActive()) {
			// 끝나는 전이. 실행된 적이 있으면 끝난 시각까지의 사용분을 같은 트랜잭션에서 정산한다(실행된 적이 없으면 과금이 없다).
			// 전이가 롤백되면 정산도 남지 않고, 한 인스턴스는 한 번만 끝나므로 정산도 한 번뿐이다
			creditService.settle(locked);
			// 소유자에게 알려야 하는 종료면 이벤트도 같은 트랜잭션에서 남긴다. 전이가 롤백되면 알림도 남지 않는다
			EventType event = endEventOf(locked);
			if (event != null) {
				eventService.recordInstanceEnded(event, locked);
			}
		}
		log.info("인스턴스 상태 변경 instanceId={} userId={} from={} to={} endReason={}", locked.getId(),
				locked.getUser().getId(), from, locked.getStatus(), locked.getEndReason());
		return new Transit(locked, from, true);
	}

	/**
	 * 끝난 인스턴스에 남길 이벤트의 종류. 사용자나 관리자의 종료 요청으로 끝난 경우는 알릴 대상이 아니라서 null이다
	 * (강제 종료는 접수할 때 이미 알렸다).
	 */
	private static EventType endEventOf(Instance ended) {
		return switch (ended.getStatus()) {
			case REJECTED -> EventType.INSTANCE_REJECTED;
			case FAILED -> EventType.INSTANCE_START_FAILED;
			case LOST -> EventType.INSTANCE_LOST;
			// 종료됨(STOPPED)이면 실행 중에 비정상 종료된 경우(HOST_OOM, KILLED, VRAM_OVERUSE, DISK_OVERUSE)만 알린다
			case STOPPED -> ended.getEndReason() != null && !ended.getEndReason().isStopRequest()
					? EventType.INSTANCE_TERMINATED
					: null;
			default -> null;
		};
	}

	private Instance lock(Long instanceId) {
		return instanceRepository.findWithLockById(instanceId).orElseThrow(InstanceQueryService::notFound);
	}

	/** imageId가 없으면 기본 이미지를 사용한다. 없는 이미지와 비활성화된 이미지는 선택할 수 없다. */
	private Image imageOf(Long imageId) {
		if (imageId == null) {
			return imageService.findDefault()
					.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "사용할 수 있는 기본 이미지가 없습니다."));
		}
		return imageService.findById(imageId).filter(Image::isEnabled)
				.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "선택할 수 없는 이미지입니다."));
	}

	/** 중복을 확인한 뒤 저장하기 전에 같은 접속 이름의 활성 인스턴스가 생겼을 수 있다. 바로 DB에 반영해(flush) 유니크 제약 위반을 여기서 이름 중복 오류로 바꾼다. */
	private Instance saveUniqueName(Instance instance) {
		try {
			return instanceRepository.saveAndFlush(instance);
		} catch (DataIntegrityViolationException e) {
			// instance에서 유니크 제약이 적용된 값은 활성 인스턴스의 접속 이름뿐이다
			if (DbConstraints.isUniqueViolation(e)) {
				throw nameDuplicated(instance.getName());
			}
			throw e;
		}
	}

	private static ApiException nameDuplicated(String name) {
		return name == null
				? new ApiException(ErrorCode.INSTANCE_NAME_DUPLICATED, "기본 인스턴스가 이미 있습니다. 이름을 붙여 만들어 주세요.")
				: new ApiException(ErrorCode.INSTANCE_NAME_DUPLICATED);
	}

	private String newToken() {
		byte[] bytes = new byte[TOKEN_BYTES];
		secureRandom.nextBytes(bytes);
		return HexFormat.of().formatHex(bytes);
	}
}
