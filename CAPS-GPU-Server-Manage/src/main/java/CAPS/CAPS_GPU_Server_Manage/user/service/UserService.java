package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.auth.service.RefreshTokenService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AdminUserResponse;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ApproveUserRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AuthInfo;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ChangePasswordRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.MeResponse;
import CAPS.CAPS_GPU_Server_Manage.user.repository.SshKeyRepository;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 계정: 가입 신청 저장, 내 정보, 비밀번호 변경, 가입 승인 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

	private final UserRepository userRepository;
	private final SshKeyRepository sshKeyRepository;
	private final LabService labService;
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
			// 같은 학번의 신청이 동시에 들어와 유일 제약에 걸린 경우만 중복으로 답한다. 다른 DB 오류는 그대로 올린다
			if (isUniqueViolation(e)) {
				throw new ApiException(ErrorCode.STUDENT_NO_DUPLICATED);
			}
			throw e;
		}
	}

	/** users에서 유일 제약이 걸린 값은 학번뿐이다. */
	private static boolean isUniqueViolation(DataIntegrityViolationException e) {
		return e.getCause() instanceof ConstraintViolationException violation
				&& violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE;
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

	/** 가입 신청을 승인한다. 역할과 소속을 함께 정할 수 있다. adminId는 승인한 관리자다. */
	@Transactional
	public AdminUserResponse approve(Long adminId, Long userId, ApproveUserRequest request) {
		User user = userRepository.findWithLabById(userId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "사용자를 찾을 수 없습니다."));
		if (!user.isPending()) {
			throw new ApiException(ErrorCode.USER_NOT_PENDING);
		}
		Role role = request != null && request.role() != null ? request.role() : user.getRole();
		Lab lab = request != null && request.labId() != null ? labService.getById(request.labId()) : user.getLab();
		user.approve(role, lab);
		log.info("가입 승인 userId={} role={} labId={} adminId={}", userId, role, lab == null ? null : lab.getId(),
				adminId);
		// 활성 인스턴스 수는 6단계(인스턴스)에서 채운다. 승인 직후에는 0이다
		return AdminUserResponse.of(user, 0);
	}
}
