package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.auth.service.PasswordAttemptLimiter;
import CAPS.CAPS_GPU_Server_Manage.auth.service.LoginSessionService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AuthInfo;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ChangePasswordRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.MeResponse;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 가입 신청 저장, 인증용 계정 조회, 내 정보, 비밀번호 변경, 정산된 크레딧 잔액 조회와 변경, 알림을 읽은 시각 기록.
 * 관리자의 사용자 관리는 AdminUserService에 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

	private final UserRepository userRepository;
	private final SshKeyRepository sshKeyRepository;
	private final LoginSessionService loginSessionService;
	private final PasswordAttemptLimiter passwordAttemptLimiter;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;

	/** 이용 기간은 서울 날짜로 센다 */
	public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	/** 가입 신청을 승인 대기 계정으로 저장한다. 이름은 앞뒤 공백을 제거하고 저장한다. */
	@Transactional
	public User registerPending(String studentNo, String name, String rawPassword) {
		if (userRepository.existsByStudentNo(studentNo)) {
			throw new ApiException(ErrorCode.STUDENT_NO_DUPLICATED);
		}
		try {
			return userRepository
					.saveAndFlush(User.pending(studentNo, name.strip(), passwordEncoder.encode(rawPassword)));
		} catch (DataIntegrityViolationException e) {
			// 같은 학번의 신청이 동시에 들어와 유니크 제약을 위반한 경우만 중복 오류로 응답한다. 다른 DB 오류는 그대로 던진다.
			// users에서 유니크 제약이 적용된 컬럼은 학번뿐이다
			if (DbConstraints.isUniqueViolation(e)) {
				throw new ApiException(ErrorCode.STUDENT_NO_DUPLICATED);
			}
			throw e;
		}
	}

	@Transactional(readOnly = true)
	public Optional<User> findByStudentNo(String studentNo) {
		return userRepository.findByStudentNo(studentNo);
	}

	/** 계정. 없으면 404 */
	@Transactional(readOnly = true)
	public User findById(Long userId) {
		return userRepository.findWithLabById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** 인증 필터와 토큰 재발급에서 사용하는 계정의 현재 상태 */
	@Transactional(readOnly = true)
	public Optional<AuthInfo> findAuthInfo(Long userId) {
		return userRepository.findById(userId).map(user -> new AuthInfo(user.getId(), user.getStudentNo(),
				user.getRole(), user.getStatus(), user.isMustChangePassword(), user.isTwoFactorEnabled()));
	}

	/**
	 * 사용자의 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 사용자의 행을 잠그려는 다른 요청은 여기서 기다린다.
	 * 인스턴스 생성에서 동시 인스턴스 상한과 이름 중복을 한 번에 한 요청씩 확인할 때, 크레딧 정산에서 잔액을 변경할 때 사용한다.
	 * 호출한 쪽이 같은 트랜잭션에서 이 계정을 먼저 조회했더라도 잠근 뒤의 값을 반환한다(잠근 직후에 다시 조회한다).
	 */
	@Transactional
	public User lock(Long userId) {
		User user = userRepository.findWithLockById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		// 잠그기 전에 조회한 잔액에 더하면 그사이 다른 요청이 바꾼 값이 유실된다. 잠근 뒤의 값을 다시 조회한다
		userRepository.reload(user);
		return user;
	}

	/**
	 * userIds의 사용자 행을 id 순서로 잠그고 조회한다. 하나라도 없으면 404 예외를 던진다.
	 * 크레딧 부여처럼 여러 계정을 한꺼번에 수정하는 처리에서 사용한다.
	 * lock과 달리 잠근 뒤에 다시 조회하지 않는다. 호출하는 트랜잭션에서 이 계정들을 먼저 조회했다면 잠그기 전의 값이 반환되므로,
	 * 이 메서드로 처음 조회해야 한다.
	 */
	@Transactional
	public List<User> lockAll(Collection<Long> userIds) {
		List<User> users = userRepository.findWithLockByIdInOrderByIdAsc(userIds);
		if (users.size() != new HashSet<>(userIds).size()) {
			throw new ApiException(ErrorCode.NOT_FOUND, "사용자를 찾을 수 없습니다.");
		}
		return users;
	}

	/** 행을 조회하지 않고 사용자를 가리키기만 하는 참조. 다른 테이블의 행에 "누가 했는지"를 기록할 때 사용한다. */
	public User reference(Long userId) {
		return userRepository.getReferenceById(userId);
	}

	/** 정산된 크레딧 잔액(users.credit_balance) */
	@Transactional(readOnly = true)
	public BigDecimal creditBalance(Long userId) {
		return userRepository.findById(userId).map(User::getCreditBalance)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/**
	 * 잠가 둔 계정의 정산된 잔액에 amount를 더하고(음수면 줄인다) 바뀐 잔액을 반환한다.
	 * 호출하는 쪽(크레딧)은 같은 트랜잭션에서 원장에 항목을 기록한다. 잔액을 바꾸는 곳은 여기 하나뿐이다.
	 * 잔액이 0 아래로 내려가는 amount는 받지 않는다(IllegalStateException).
	 * locked는 이 트랜잭션에서 lock이나 lockAll로 잠그고 조회한 계정이어야 한다.
	 */
	@Transactional
	public BigDecimal addCredit(User locked, BigDecimal amount) {
		locked.addCredit(amount);
		return locked.getCreditBalance();
	}

	@Transactional(readOnly = true)
	public MeResponse getMe(Long userId) {
		User user = userRepository.findWithLabById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		return MeResponse.of(user, (int) sshKeyRepository.countUsable(userId, clock.instant()),
				(int) userRepository.countNotificationsAfter(userId, user.getNotificationsReadAt()));
	}

	/**
	 * 지금까지의 알림을 모두 읽음으로 기록한다(users.notifications_read_at). 알림(event 도메인)의 NotificationService가 호출한다.
	 * 바뀐 컬럼만 갱신하므로 그사이 다른 요청이 수정한 잔액이나 상태를 덮어쓰지 않는다.
	 */
	@Transactional
	public void markNotificationsRead(Long userId, Instant now) {
		User user = userRepository.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		user.markNotificationsRead(now);
	}

	/**
	 * 비밀번호를 바꾸고, 요청한 세션(sessionId)을 제외한 이 계정의 로그인 세션을 모두 삭제한다. 다른 기기의 액세스 토큰도 바로 무효가 된다.
	 * 현재 비밀번호를 여러 번 틀리면 로그인과 같은 횟수 제한이 적용된다(429). 다른 사용자의 액세스 토큰을 얻은 공격자가
	 * 현재 비밀번호를 하나씩 대입해 보다가 맞히면 비밀번호를 바꿔 계정을 탈취할 수 있기 때문이다.
	 */
	@Transactional
	public void changePassword(Long userId, Long sessionId, ChangePasswordRequest request) {
		User user = userRepository.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!passwordAttemptLimiter.tryAcquire(user.getStudentNo(), null)) {
			log.warn("비밀번호 변경 시도 제한 userId={}", userId);
			throw new ApiException(ErrorCode.TOO_MANY_REQUESTS, "비밀번호를 여러 번 틀렸습니다. 잠시 뒤에 다시 시도해 주세요.");
		}
		if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
			log.info("비밀번호 변경 실패(현재 비밀번호 불일치) userId={}", userId);
			throw new ApiException(ErrorCode.PASSWORD_MISMATCH);
		}
		passwordAttemptLimiter.succeeded(user.getStudentNo(), null);
		// 관리자가 명단으로 만든 계정은 가입 화면을 거치지 않았다. 첫 비밀번호 변경에서 개인정보 수집·이용에 동의받는다
		if (user.getConsentVersion() == null) {
			if (!Boolean.TRUE.equals(request.consent())) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "개인정보 수집·이용 안내에 동의해 주세요.");
			}
			user.recordConsent(CAPS.CAPS_GPU_Server_Manage.auth.service.Consent.VERSION, clock.instant());
		}
		user.changePassword(passwordEncoder.encode(request.newPassword()));
		loginSessionService.revokeOthers(userId, sessionId);
		log.info("비밀번호 변경 userId={}", userId);
	}
}
