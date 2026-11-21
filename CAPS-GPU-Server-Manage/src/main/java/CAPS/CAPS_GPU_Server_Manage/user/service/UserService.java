package CAPS.CAPS_GPU_Server_Manage.user.service;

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
import CAPS.CAPS_GPU_Server_Manage.auth.service.RefreshTokenService;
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
 * 계정: 가입 신청 저장, 인증에 쓰는 조회, 내 정보, 비밀번호 변경, 정산된 크레딧 잔액을 읽고 고치는 일, 알림을 읽은 시각을 적는 일.
 * 관리자의 사용자 관리는 AdminUserService에 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

	private final UserRepository userRepository;
	private final SshKeyRepository sshKeyRepository;
	private final RefreshTokenService refreshTokenService;
	private final PasswordAttemptLimiter passwordAttemptLimiter;
	private final PasswordEncoder passwordEncoder;

	/** 가입 신청을 승인 대기 계정으로 저장한다. 이름은 앞뒤의 공백을 떼고 저장한다. */
	@Transactional
	public User registerPending(String studentNo, String name, String rawPassword) {
		if (userRepository.existsByStudentNo(studentNo)) {
			throw new ApiException(ErrorCode.STUDENT_NO_DUPLICATED);
		}
		try {
			return userRepository
					.saveAndFlush(User.pending(studentNo, name.strip(), passwordEncoder.encode(rawPassword)));
		} catch (DataIntegrityViolationException e) {
			// 같은 학번의 신청이 동시에 들어와 유일 제약에 걸린 경우만 중복으로 답한다. 다른 DB 오류는 그대로 올린다.
			// users에서 유일 제약이 걸린 값은 학번뿐이다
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

	/** 인증 필터와 토큰 재발급이 쓰는 계정의 현재 상태 */
	@Transactional(readOnly = true)
	public Optional<AuthInfo> findAuthInfo(Long userId) {
		return userRepository.findById(userId).map(user -> new AuthInfo(user.getId(), user.getStudentNo(),
				user.getRole(), user.getStatus(), user.isMustChangePassword()));
	}

	/**
	 * 그 사용자의 행을 잠그고 읽는다. 트랜잭션이 끝날 때까지 같은 사용자의 다른 요청은 여기서 기다린다.
	 * 인스턴스 생성이 동시 인스턴스 상한과 이름 중복을 하나씩 차례로 확인할 때, 크레딧 정산이 잔액을 고칠 때 쓴다.
	 * 다른 도메인의 트랜잭션 안에서 불리므로, 그 트랜잭션이 잠그기 전에 이 계정을 읽어 두었더라도 잠근 뒤의 값을 돌려준다.
	 */
	@Transactional
	public User lock(Long userId) {
		User user = userRepository.findWithLockById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		// 잠그기 전에 읽어 둔 잔액에 더하면 그사이 다른 요청이 바꾼 것을 잃는다. 잠근 뒤의 값으로 다시 읽는다
		userRepository.reload(user);
		return user;
	}

	/**
	 * 그 사용자들의 행을 id 순서로 잠그고 읽는다. 하나라도 없으면 404다.
	 * 크레딧 부여처럼 여러 계정을 한꺼번에 고치는 처리가 쓴다. 그 트랜잭션에서 이 계정들을 처음 읽는 자리여야 한다(다시 읽지 않는다).
	 */
	@Transactional
	public List<User> lockAll(Collection<Long> userIds) {
		List<User> users = userRepository.findWithLockByIdInOrderByIdAsc(userIds);
		if (users.size() != new HashSet<>(userIds).size()) {
			throw new ApiException(ErrorCode.NOT_FOUND, "사용자를 찾을 수 없습니다.");
		}
		return users;
	}

	/** 행을 읽지 않고 그 사용자를 가리키기만 하는 참조. 다른 표의 줄에 "누가 했는지"를 적을 때 쓴다 */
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
	 * 잠가 둔 계정의 정산된 잔액에 그만큼을 더하고(음수면 줄인다) 바뀐 잔액을 돌려준다.
	 * 부르는 쪽(크레딧)은 같은 트랜잭션에서 원장에 한 줄을 적는다. 잔액을 바꾸는 곳은 여기 하나뿐이다.
	 * locked는 이 트랜잭션에서 lock이나 lockAll로 잠그고 읽은 것이어야 한다.
	 */
	@Transactional
	public BigDecimal addCredit(User locked, BigDecimal amount) {
		locked.addCredit(amount);
		return locked.getCreditBalance();
	}

	@Transactional(readOnly = true)
	public MeResponse getMe(Long userId) {
		User user = userRepository.findWithLabById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		return MeResponse.of(user, (int) sshKeyRepository.countByUserId(userId),
				(int) userRepository.countNotificationsAfter(userId, user.getNotificationsReadAt()));
	}

	/**
	 * 지금까지의 알림을 모두 읽은 것으로 적는다(users.notifications_read_at). 알림(event 도메인)의 NotificationService가 부른다.
	 * 바뀐 칸만 쓰므로 그사이 다른 요청이 고친 잔액이나 상태를 건드리지 않는다.
	 */
	@Transactional
	public void markNotificationsRead(Long userId, Instant now) {
		User user = userRepository.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		user.markNotificationsRead(now);
	}

	/**
	 * 비밀번호를 바꾸고, 이 로그인을 뺀 나머지 리프레시 토큰을 폐기한다.
	 * 현재 비밀번호를 여러 번 틀리면 로그인과 같은 횟수 제한에 걸린다(429). 남의 액세스 토큰을 손에 넣은 쪽이
	 * 현재 비밀번호를 하나씩 넣어 보다가 맞히면 비밀번호를 바꿔 계정을 가져갈 수 있기 때문이다.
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
		user.changePassword(passwordEncoder.encode(request.newPassword()));
		refreshTokenService.revokeOthers(userId, sessionId);
		log.info("비밀번호 변경 userId={}", userId);
	}
}
