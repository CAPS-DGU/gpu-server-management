package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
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
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.service.SeatService;
import CAPS.CAPS_GPU_Server_Manage.tier.service.TierService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 인스턴스: 생성 접수, 종료 접수, 관리자의 강제 종료 접수, 그리고 상태 전이.
 * 백엔드는 요청을 적어 둘 뿐이고 실제로 띄우고 끄는 일은 Runner가 한다. 결과는 Runner의 보고로 돌아온다.
 * 상태는 transit 한 곳에서만 바뀐다. 사용자 요청, 주기 작업, Runner 보고가 같은 규칙을 지난다.
 * 소유자에게 알릴 일(강제 종료, 거절, 시작 실패, 비정상 종료, 상실)은 그 상태 변경과 같은 트랜잭션에서 이벤트로 남긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceService {

	/** 웹 도구 토큰의 길이. 난수 32바이트를 16진수 64자로 적는다 */
	private static final int TOKEN_BYTES = 32;

	private static final String TIMEOUT_MESSAGE = "장비가 제한 시간 안에 요청을 가져가지 않았습니다.";

	private final InstanceRepository instanceRepository;
	private final InstanceQueryService instanceQueryService;
	private final UserService userService;
	private final TierService tierService;
	private final ImageService imageService;
	private final SeatService seatService;
	private final CreditService creditService;
	private final EventService eventService;
	private final AppProperties properties;
	private final Clock clock;
	private final SecureRandom secureRandom = new SecureRandom();

	/** 전이의 결과. applied가 false면 그 상태(from)에서는 할 수 없는 전이라 아무것도 바뀌지 않은 것이다 */
	public record Transit(Instance instance, InstanceStatus from, boolean applied) {
	}

	/**
	 * 생성 요청을 접수한다. 티어 → 이미지 → 동시 인스턴스 상한 → 이름 중복 → 빈 자리 → 크레딧 순서로 확인하고 REQUESTED로 저장한다.
	 * 빈 자리 확인은 안내용이다. 실제로 놓을 수 있는지는 Runner가 판정하고, 그사이 자리가 차면 거절됨(REJECTED)으로 끝난다.
	 * 크레딧은 강제가 켜져 있을 때만 본다(app.credit.enforce).
	 */
	@Transactional
	public InstanceDetail create(Long userId, CreateInstanceRequest request) {
		// 같은 사용자의 요청이 동시에 와도 상한과 이름 중복이 지켜지게, 하나씩 차례로 처리한다
		User user = userService.lock(userId);
		Tier tier = tierService.findById(request.tierId())
				.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "티어를 찾을 수 없습니다."));
		if (!tier.isEnabled()) {
			throw new ApiException(ErrorCode.TIER_NOT_ALLOWED, "지금은 선택할 수 없는 티어입니다.");
		}
		if (user.getRole() == Role.STUDENT && !tier.isPractice()) {
			throw new ApiException(ErrorCode.TIER_NOT_ALLOWED, "수강생은 실습 티어만 선택할 수 있습니다.");
		}
		Image image = imageOf(request.imageId());

		int limit = properties.instance().maxActive().forRole(user.getRole());
		if (instanceRepository.countActiveByUserId(userId) >= limit) {
			throw new ApiException(ErrorCode.INSTANCE_LIMIT_EXCEEDED,
					"동시에 실행할 수 있는 인스턴스는 %d개까지입니다. 먼저 다른 인스턴스를 종료해 주세요.".formatted(limit));
		}
		if (instanceRepository.existsActiveBySshUsername(Instance.sshUsernameOf(user.getStudentNo(), request.name()))) {
			throw nameDuplicated(request.name());
		}
		if (seatService.countByTier().getOrDefault(tier.getId(), SeatService.Seats.NONE).available() <= 0) {
			throw new ApiException(ErrorCode.NO_CAPACITY);
		}
		// 크레딧 강제가 켜져 있고 추정 잔액이 0 이하면 409 INSUFFICIENT_CREDIT다
		creditService.requireCredit(user);

		Instance instance = saveUniqueName(Instance.request(user, tier, image, request.name(), newToken()));
		log.info("인스턴스 생성 접수 instanceId={} userId={} tierId={} imageId={}", instance.getId(), userId, tier.getId(),
				image.getId());
		return instanceQueryService.toDetail(instance);
	}

	/**
	 * 종료를 접수한다. 접수·준비·실행 중이면 종료 중(STOPPING)으로 바꾼다. 이미 종료 중이면 그대로 두고, 끝난 것이면 409다.
	 * 남의 인스턴스는 없는 것과 똑같이 404로 답한다. 관리자가 남의 인스턴스를 끌 때는 사유를 남기는 강제 종료를 쓴다.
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
	 * 관리자가 사유를 적어 종료를 접수한다. 접수·준비·실행 중인 인스턴스에만 된다. 이미 종료 중이거나 끝난 것이면 409다.
	 * 소유자에게 사유와 함께 알림을 남긴다.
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
		// 사유의 글은 로그에 남기지 않는다. 인스턴스의 end_message에 있다
		log.info("인스턴스 강제 종료 접수 instanceId={} userId={} adminId={}", instanceId, instance.getUser().getId(),
				adminId);
		return AdminInstanceRow.from(instance);
	}

	/**
	 * 상태 전이의 한 곳. 인스턴스 행을 잠그고, 지금 상태에서 갈 수 있는지 판정하고, 그 전이와 함께 적을 것을 적는다.
	 * 할 수 없는 전이면 아무것도 바꾸지 않고 결과의 applied가 false다. 어떻게 답할지는 부른 쪽이 정한다
	 * (사용자 요청은 409 INVALID_INSTANCE_STATE, Runner 보고는 같은 상태의 재전송이면 200이고 아니면 409 INVALID_TRANSITION).
	 */
	@Transactional
	public Transit transit(Long instanceId, InstanceTransition transition) {
		return transit(lock(instanceId), transition);
	}

	/**
	 * 요청 무응답 처리 한 건. 그 시각보다 먼저 요청됐는데 아직 어느 카드에도 놓이지 않은 인스턴스를 끝낸다.
	 * 접수 상태면 시작 실패(RUNNER_TIMEOUT)로, 놓이기 전에 종료를 누른 것이면 그때 적은 사유 그대로 종료됨으로 끝낸다.
	 * 실행된 적이 없으므로 과금은 없다. 잠그는 사이에 Runner의 보고가 먼저 왔으면 건드리지 않고 false를 돌려준다.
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

	// ── 내부 ──

	/** 잠가 둔 인스턴스에 전이를 적용한다. 상태를 바꾸는 코드는 여기 하나뿐이다. */
	private Transit transit(Instance locked, InstanceTransition transition) {
		InstanceStatus from = locked.getStatus();
		if (!locked.apply(transition)) {
			return new Transit(locked, from, false);
		}
		if (!locked.isActive()) {
			// 끝나는 전이. 실행된 적이 있으면 끝난 시각까지의 사용분을 같은 트랜잭션에서 정산한다(실행된 적이 없으면 과금이 없다).
			// 전이가 되돌려지면 정산도 남지 않고, 한 인스턴스는 한 번만 끝나므로 정산도 한 번이다
			creditService.settle(locked);
			// 소유자에게 알릴 끝남이면 이벤트도 같은 트랜잭션에서 남긴다. 전이가 되돌려지면 알림도 남지 않는다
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
	 * 끝난 인스턴스에 딸린 이벤트의 종류. 사용자나 관리자가 종료를 눌러 끝난 것은 알릴 일이 아니라 null이다
	 * (강제 종료는 접수할 때 이미 알렸다).
	 */
	private static EventType endEventOf(Instance ended) {
		return switch (ended.getStatus()) {
			case REJECTED -> EventType.INSTANCE_REJECTED;
			case FAILED -> EventType.INSTANCE_START_FAILED;
			case LOST -> EventType.INSTANCE_LOST;
			// 종료됨 가운데는 실행 중에 비정상 종료된 것(HOST_OOM, KILLED, VRAM_OVERUSE)만 알린다
			case STOPPED -> ended.getEndReason() != null && !ended.getEndReason().isStopRequest()
					? EventType.INSTANCE_TERMINATED
					: null;
			default -> null;
		};
	}

	private Instance lock(Long instanceId) {
		return instanceRepository.findWithLockById(instanceId).orElseThrow(InstanceQueryService::notFound);
	}

	/** imageId가 없으면 기본 이미지를 쓴다. 없는 이미지와 꺼진 이미지는 고를 수 없다. */
	private Image imageOf(Long imageId) {
		if (imageId == null) {
			return imageService.findDefault()
					.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "사용할 수 있는 기본 이미지가 없습니다."));
		}
		return imageService.findById(imageId).filter(Image::isEnabled)
				.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "선택할 수 없는 이미지입니다."));
	}

	/** 바로 DB에 써서, 먼저 확인할 때는 없던 접속 이름이 그사이 생긴 경우(유일 제약)를 여기서 중복으로 답한다. */
	private Instance saveUniqueName(Instance instance) {
		try {
			return instanceRepository.saveAndFlush(instance);
		} catch (DataIntegrityViolationException e) {
			// instance에서 유일 제약이 걸린 값은 활성 인스턴스의 접속 이름뿐이다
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
