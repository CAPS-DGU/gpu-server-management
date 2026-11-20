package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

/** 계정: 가입 신청 저장, 인증에 쓰는 조회, 내 정보, 비밀번호 변경. 관리자의 사용자 관리는 AdminUserService에 있다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

	private final UserRepository userRepository;
	private final SshKeyRepository sshKeyRepository;
	private final RefreshTokenService refreshTokenService;
	private final PasswordEncoder passwordEncoder;

	/** 가입 신청을 승인 대기 계정으로 저장한다. */
	@Transactional
	public User registerPending(String studentNo, String name, String rawPassword) {
		if (userRepository.existsByStudentNo(studentNo)) {
			throw new ApiException(ErrorCode.STUDENT_NO_DUPLICATED);
		}
		try {
			return userRepository.saveAndFlush(User.pending(studentNo, name, passwordEncoder.encode(rawPassword)));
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
	 * 인스턴스 생성이 동시 인스턴스 상한과 이름 중복을 하나씩 차례로 확인할 때 쓴다.
	 */
	@Transactional
	public User lock(Long userId) {
		return userRepository.findWithLockById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	@Transactional(readOnly = true)
	public MeResponse getMe(Long userId) {
		User user = userRepository.findWithLabById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		// 안 읽은 알림 수는 8단계(이벤트·알림)에서 채운다
		return MeResponse.of(user, (int) sshKeyRepository.countByUserId(userId), 0);
	}

	/** 비밀번호를 바꾸고, 이 로그인을 뺀 나머지 리프레시 토큰을 폐기한다. */
	@Transactional
	public void changePassword(Long userId, Long sessionId, ChangePasswordRequest request) {
		User user = userRepository.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
			log.info("비밀번호 변경 실패(현재 비밀번호 불일치) userId={}", userId);
			throw new ApiException(ErrorCode.PASSWORD_MISMATCH);
		}
		user.changePassword(passwordEncoder.encode(request.newPassword()));
		refreshTokenService.revokeOthers(userId, sessionId);
		log.info("비밀번호 변경 userId={}", userId);
	}
}
