package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.auth.service.LoginSessionService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.TemporaryPassword;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.roster.service.RosterService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AdminUserResponse;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ApproveUserRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.ResetPasswordResponse;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UpdateUserRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 관리자의 사용자 목록, 가입 승인, 변경(역할, 소속, 이름, 상태), 삭제(가입 신청 거절 포함), 비밀번호 초기화.
 * 로그에는 이름과 임시 비밀번호를 남기지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserService {

	private final UserRepository userRepository;
	private final LabService labService;
	private final LoginSessionService loginSessionService;
	private final PasswordEncoder passwordEncoder;
	private final RosterService rosterService;
	private final Clock clock;
	private final SecureRandom secureRandom = new SecureRandom();

	/** 사용자 목록. 승인 대기 계정이 맨 위에 오고 그다음은 최근 가입순이다. */
	@Transactional(readOnly = true)
	public PageResponse<AdminUserResponse> list(UserSearchCondition condition, Pageable pageable) {
		Page<User> users = userRepository.search(condition, pageable);
		Map<Long, Long> activeInstances = userRepository
				.countActiveInstancesByUser(users.getContent().stream().map(User::getId).toList());
		Map<Long, AdminUserResponse.RosterHint> hints = rosterService.hintsFor(users.getContent());
		return PageResponse.from(users.map(user -> AdminUserResponse.of(user,
				activeInstances.getOrDefault(user.getId(), 0L).intValue(), hints.get(user.getId()))));
	}

	/** 가입 신청을 승인한다. 역할과 소속을 함께 지정할 수 있다. adminId는 승인한 관리자다. */
	@Transactional
	public AdminUserResponse approve(Long adminId, Long userId, ApproveUserRequest request) {
		User user = lockForChange(adminId, userId);
		if (!user.isPending()) {
			throw new ApiException(ErrorCode.USER_NOT_PENDING);
		}
		Role role = request != null && request.role() != null ? request.role() : user.getRole();
		Lab lab = request != null && request.labId() != null ? labService.getById(request.labId()) : user.getLab();
		user.approve(role, lab);
		user.recordApproval(userRepository.getReferenceById(adminId), null, clock.instant());
		log.info("가입 승인 userId={} role={} labId={} adminId={}", userId, role, idOf(lab), adminId);
		// 승인 대기 계정은 로그인한 적이 없어 인스턴스가 없다
		return AdminUserResponse.of(user, 0);
	}

	/**
	 * 보낸 필드만 바꾼다. 상태는 ACTIVE와 DISABLED 사이에서만 바꾸고, 승인 대기 계정의 상태는 여기서 바꾸지 않는다.
	 * 관리자가 자기 계정의 역할이나 상태를 현재와 다른 값으로 바꾸려 하면 거절한다. 실수로 관리자가 한 명도 남지 않는 상황을 막기 위해서다.
	 * 현재와 같은 값을 보낸 요청은 거절하지 않는다. 자기 계정의 비밀번호 초기화(resetPassword)도 막지 않는다.
	 */
	@Transactional
	public AdminUserResponse update(Long adminId, Long userId, UpdateUserRequest request) {
		User user = lockForChange(adminId, userId);
		UserStatus status = request.getStatus();
		Role role = request.getRole();
		if (status == UserStatus.PENDING) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "상태는 ACTIVE 또는 DISABLED로만 바꿀 수 있습니다.");
		}
		if (status != null && user.isPending()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "승인 대기 계정은 승인하거나 삭제해 주세요.");
		}
		boolean changesRole = role != null && role != user.getRole();
		boolean changesStatus = status != null && status != user.getStatus();
		if (adminId.equals(userId) && (changesRole || changesStatus)) {
			throw new ApiException(ErrorCode.FORBIDDEN, "자기 계정의 역할과 상태는 바꿀 수 없습니다.");
		}
		// 관리자가 자기 계정의 이용 기한을 지난 날로 정하면 스스로 막혀 관리자가 없어질 수 있다
		if (adminId.equals(userId) && request.changesAccessUntil() && request.getAccessUntil() != null
				&& request.getAccessUntil().isBefore(java.time.LocalDate.now(clock.withZone(UserService.SEOUL)))) {
			throw new ApiException(ErrorCode.FORBIDDEN, "자기 계정의 이용 기한을 지난 날로 정할 수 없습니다.");
		}
		// 없는 연구실이면 아무것도 바꾸지 않고 404 예외를 던진다
		Lab lab = request.changesLab() && request.getLabId() != null ? labService.getById(request.getLabId()) : null;

		// 실제로 달라진 필드만 수정하고, 무엇이 바뀌었는지 로그에 남긴다
		List<String> changed = new ArrayList<>();
		String name = request.getName() == null ? null : request.getName().strip();
		if (name != null && !name.equals(user.getName())) {
			user.rename(name);
			changed.add("name");
		}
		if (changesRole) {
			user.changeRole(role);
			changed.add("role");
		}
		if (request.changesLab() && !Objects.equals(idOf(lab), idOf(user.getLab()))) {
			user.changeLab(lab);
			changed.add("lab");
		}
		if (changesStatus) {
			user.changeStatus(status);
			changed.add("status");
		}
		if (request.changesAccessUntil() && !Objects.equals(request.getAccessUntil(), user.getAccessUntil())) {
			user.changeAccessUntil(request.getAccessUntil());
			changed.add("accessUntil");
		}
		if (status == UserStatus.DISABLED) {
			// 비활성화한 계정의 로그인 세션을 모두 삭제한다. 실행 중인 인스턴스는 그대로 둔다
			loginSessionService.revokeOthers(userId, null);
		}
		if (!changed.isEmpty()) {
			log.info("사용자 정보 변경 userId={} changed={} role={} labId={} status={} accessUntil={} adminId={}", userId, changed,
					user.getRole(), idOf(user.getLab()), user.getStatus(), user.getAccessUntil(), adminId);
		}
		return AdminUserResponse.of(user,
				userRepository.countActiveInstancesByUser(List.of(userId)).getOrDefault(userId, 0L).intValue());
	}

	private static Long idOf(Lab lab) {
		return lab == null ? null : lab.getId();
	}

	/**
	 * 가입 신청을 거절하거나 잘못 만든 계정을 삭제한다. SSH 키는 DB가 함께 삭제하고(ON DELETE CASCADE), 로그인 세션은 Redis에서 삭제한다.
	 * 인스턴스나 크레딧 원장이 이 계정을 참조하고 있으면 외래 키 제약 때문에 삭제가 실패하고, 그때는 409 USER_IN_USE 예외를 던진다.
	 */
	@Transactional
	public void delete(Long adminId, Long userId) {
		if (adminId.equals(userId)) {
			throw new ApiException(ErrorCode.FORBIDDEN, "자기 계정은 삭제할 수 없습니다.");
		}
		User user = lockForChange(adminId, userId);
		boolean pending = user.isPending();
		try {
			userRepository.delete(user);
			// 바로 DB에 보내, 삭제가 실패하면 여기서 알 수 있게 한다
			userRepository.flush();
		} catch (DataIntegrityViolationException e) {
			if (DbConstraints.isForeignKeyViolation(e)) {
				throw new ApiException(ErrorCode.USER_IN_USE);
			}
			throw e;
		}
		loginSessionService.revokeOthers(userId, null);
		log.info("{} userId={} adminId={}", pending ? "가입 신청 거절" : "계정 삭제", userId, adminId);
	}

	/**
	 * 임시 비밀번호로 바꾸고 계정의 로그인 세션을 모두 삭제한다.
	 * 임시 비밀번호의 원문은 응답으로만 전달하고 로그와 DB에 남기지 않는다(DB에는 해시만 저장한다).
	 */
	@Transactional
	public ResetPasswordResponse resetPassword(Long adminId, Long userId) {
		User user = lockForChange(adminId, userId);
		String temporaryPassword = TemporaryPassword.generate(secureRandom);
		user.resetPassword(passwordEncoder.encode(temporaryPassword));
		loginSessionService.revokeOthers(userId, null);
		log.info("비밀번호 초기화 userId={} adminId={}", userId, adminId);
		return new ResetPasswordResponse(temporaryPassword);
	}

	/**
	 * 요청한 관리자와 대상 계정의 행을 잠그고 대상을 반환한다. 트랜잭션이 끝날 때까지 같은 계정을 수정하는 다른 요청은 기다린다.
	 * 잠근 뒤에 요청한 쪽이 아직 활성 관리자인지 다시 확인한다. 두 관리자가 동시에 서로의 역할을 낮추거나 서로를 삭제해도
	 * 한쪽만 통과하므로 관리자가 한 명도 남지 않는 상황은 생기지 않는다.
	 * 두 요청 사이에 데드락이 발생하지 않도록, 항상 id가 작은 쪽부터 잠근다.
	 */
	private User lockForChange(Long adminId, Long userId) {
		Optional<User> lower = userRepository.findWithLockById(Math.min(adminId, userId));
		Optional<User> higher = adminId.equals(userId) ? lower
				: userRepository.findWithLockById(Math.max(adminId, userId));
		Optional<User> admin = adminId <= userId ? lower : higher;
		Optional<User> target = adminId <= userId ? higher : lower;
		if (admin.filter(User::isActiveAdmin).isEmpty()) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
		return target.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "사용자를 찾을 수 없습니다."));
	}
}
