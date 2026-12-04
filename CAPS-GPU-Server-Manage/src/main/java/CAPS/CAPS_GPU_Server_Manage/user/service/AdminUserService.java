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
import CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.service.LabService;
import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.TemporaryPassword;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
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
 * 삭제는 계정의 기록(인스턴스, 크레딧, 알림)을 가진 도메인의 서비스에 각각 지우게 하고, 계정의 행은 마지막에 지운다.
 * 로그에는 이름과 임시 비밀번호를 남기지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserService {

	private final UserRepository userRepository;
	private final LabService labService;
	private final CAPS.CAPS_GPU_Server_Manage.lab.service.LabMemberService labMemberService;
	private final LoginSessionService loginSessionService;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;
	private final AccountStatusService accountStatusService;
	private final HomeService homeService;
	private final EventService eventService;
	private final CreditService creditService;
	private final InstanceService instanceService;
	private final SecureRandom secureRandom = new SecureRandom();

	/** 사용자 목록. 승인 대기 계정이 맨 위에 오고 그다음은 최근 가입순이다. */
	@Transactional(readOnly = true)
	public PageResponse<AdminUserResponse> list(UserSearchCondition condition, Pageable pageable) {
		Page<User> users = userRepository.search(condition, pageable);
		Map<Long, Long> activeInstances = userRepository
				.countActiveInstancesByUser(users.getContent().stream().map(User::getId).toList());
		return PageResponse.from(users.map(user -> AdminUserResponse.of(user,
				activeInstances.getOrDefault(user.getId(), 0L).intValue())));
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
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "상태는 ACTIVE, DISABLED, DORMANT로만 바꿀 수 있습니다.");
		}
		if (status != null && user.isPending()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "승인 대기 계정은 승인하거나 삭제해 주세요.");
		}
		boolean changesRole = role != null && role != user.getRole();
		boolean changesStatus = status != null && status != user.getStatus();
		if (adminId.equals(userId) && (changesRole || changesStatus)) {
			throw new ApiException(ErrorCode.FORBIDDEN, "자기 계정의 역할과 상태는 바꿀 수 없습니다.");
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
			// 전 연구실의 크레딧으로 실행 중인 인스턴스는 1시간 뒤에 중지되게 하고, 그 사용자에게 알린다
			labMemberService.leave(user, lab, adminId);
			changed.add("lab");
		}
		if (request.getLabHead() != null && request.getLabHead() != user.isLabHead()) {
			if (request.getLabHead() && user.getLab() == null) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "소속 연구실이 없는 사용자는 책임자로 지정할 수 없습니다.");
			}
			user.appointLabHead(request.getLabHead());
			changed.add("labHead");
		}
		if (changesStatus) {
			if (status == UserStatus.DORMANT) {
				String reason = request.getDormantReason() == null || request.getDormantReason().isBlank() ? "관리자 지정"
						: request.getDormantReason().strip();
				accountStatusService.makeDormant(user, reason);
			} else if (status == UserStatus.ACTIVE) {
				accountStatusService.activate(user);
			} else {
				user.changeStatus(status);
			}
			changed.add("status");
		}
		if (status == UserStatus.DISABLED) {
			// 비활성화한 계정의 로그인 세션을 모두 삭제한다. 실행 중인 인스턴스는 그대로 둔다
			loginSessionService.revokeOthers(userId, null);
		}
		if (!changed.isEmpty()) {
			log.info("사용자 정보 변경 userId={} changed={} role={} labId={} status={} adminId={}", userId, changed,
					user.getRole(), idOf(user.getLab()), user.getStatus(), adminId);
		}
		return AdminUserResponse.of(user,
				userRepository.countActiveInstancesByUser(List.of(userId)).getOrDefault(userId, 0L).intValue());
	}

	private static Long idOf(Lab lab) {
		return lab == null ? null : lab.getId();
	}

	/**
	 * 계정을 삭제한다(정상원 결정, 2026-12-03). 가입 신청의 거절도 같은 삭제다. 되돌릴 수 없다.
	 * 졸업이나 휴학처럼 당분간 쓰지 않는 계정은 휴면으로 바꾸는 것이 보통이고(파일과 기록이 남는다), 삭제는 잘못 만든 계정이나 더 둘 이유가 없는 계정에 쓴다.
	 * 활성 인스턴스(접수, 준비 중, 실행 중, 종료 중)가 있으면 409 USER_IN_USE다. 컨테이너가 끝나고 사용분을 정산한 뒤에 삭제해야 한다.
	 * 함께 지우는 것: 이 계정의 알림과 이벤트, 크레딧 내역(남은 잔액도 사라진다), 인스턴스 기록, 그리고 DB가 지우는 SSH 키, 2단계 로그인, 혜택 대상(ON DELETE CASCADE).
	 * 홈은 삭제를 요청하고 소유자를 비운다. NAS의 이미지는 Runner가 다음 동기화에서 지운다. 로그인 세션은 Redis에서 삭제한다.
	 * 남는 것: 명단 일괄 처리 기록의 그 줄(학번, 이름), 이 계정이 관리자로서 한 부여, 조정, 승인, 공지(누가 했는지만 비워진다), 관리자 피드의 "계정 삭제: 학번".
	 */
	@Transactional
	public void delete(Long adminId, Long userId) {
		if (adminId.equals(userId)) {
			throw new ApiException(ErrorCode.FORBIDDEN, "자기 계정은 삭제할 수 없습니다.");
		}
		User user = lockForChange(adminId, userId);
		boolean pending = user.isPending();
		String studentNo = user.getStudentNo();
		String name = user.getName();
		// 아래에서 무엇이든 지우기 전에 확인한다(인스턴스 기록을 지울 때 한 번 더 확인한다)
		if (userRepository.countActiveInstancesByUser(List.of(userId)).getOrDefault(userId, 0L) > 0) {
			throw new ApiException(ErrorCode.USER_IN_USE);
		}
		int homes;
		int instances;
		try {
			// 참조하는 쪽부터 지운다: 이벤트와 원장이 인스턴스를, 인스턴스가 계정을 참조한다
			homes = homeService.releaseOf(userId);
			eventService.deleteOf(userId);
			creditService.deleteLedgerOf(userId);
			instances = instanceService.deleteRecordsOf(userId);
			userRepository.delete(user);
			// 바로 DB에 보내, 삭제가 실패하면 여기서 알 수 있게 한다
			userRepository.flush();
		} catch (DataIntegrityViolationException e) {
			if (DbConstraints.isForeignKeyViolation(e)) {
				throw new ApiException(ErrorCode.USER_IN_USE, "이 계정을 참조하는 기록이 남아 있어 삭제할 수 없습니다.");
			}
			throw e;
		}
		loginSessionService.revokeOthers(userId, null);
		if (!pending) {
			// 계정이 지워져 링크할 대상이 없으므로, 활동 기록에 보일 이름과 처리한 관리자를 함께 남긴다
			String adminName = userRepository.findById(adminId).map(User::getName).orElse(null);
			eventService.recordUserDeleted(studentNo, name, adminId, adminName, instances, homes);
		}
		log.info("{} userId={} instances={} homes={} adminId={}", pending ? "가입 신청 거절" : "계정 삭제", userId, instances, homes,
				adminId);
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
