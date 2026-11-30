package CAPS.CAPS_GPU_Server_Manage.privilege.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.privilege.domain.Privilege;
import CAPS.CAPS_GPU_Server_Manage.privilege.dto.PrivilegeMemberRow;
import CAPS.CAPS_GPU_Server_Manage.privilege.dto.PrivilegeRequest;
import CAPS.CAPS_GPU_Server_Manage.privilege.dto.PrivilegeResponse;
import CAPS.CAPS_GPU_Server_Manage.privilege.repository.PrivilegeRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 혜택 관리(관리자). 사람을 더하는 일은 명단 일괄 처리(혜택 주기)가 한다 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PrivilegeService {

	private final PrivilegeRepository privilegeRepository;
	private final UserRepository userRepository;
	private final Clock clock;

	@Transactional(readOnly = true)
	public List<PrivilegeResponse> list() {
		LocalDate today = LocalDate.now(clock.withZone(UserService.SEOUL));
		return privilegeRepository.findAllByOrderByCreatedAtDescIdDesc().stream()
				.map(p -> PrivilegeResponse.of(p, today, privilegeRepository.countMembers(p.getId())))
				.toList();
	}

	@Transactional
	public PrivilegeResponse create(Long adminId, PrivilegeRequest request) {
		String name = request.name().strip();
		if (privilegeRepository.existsByName(name)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 이름의 혜택이 있습니다.");
		}
		Privilege p = privilegeRepository.save(Privilege.create(name, request.monthlyCredits(), request.endsOn(), blank(request.note()),
				userRepository.getReferenceById(adminId)));
		log.info("혜택 만듦 privilegeId={} monthlyCredits={} endsOn={} adminId={}", p.getId(), p.getMonthlyCredits(), p.getEndsOn(), adminId);
		return PrivilegeResponse.of(p, today(), 0);
	}

	@Transactional
	public PrivilegeResponse update(Long privilegeId, PrivilegeRequest request) {
		Privilege p = find(privilegeId);
		String name = request.name().strip();
		if (privilegeRepository.existsByNameAndIdNot(name, privilegeId)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 이름의 혜택이 있습니다.");
		}
		p.change(name, request.monthlyCredits(), request.endsOn(), blank(request.note()));
		log.info("혜택 수정 privilegeId={} monthlyCredits={} endsOn={}", p.getId(), p.getMonthlyCredits(), p.getEndsOn());
		return PrivilegeResponse.of(p, today(), privilegeRepository.countMembers(p.getId()));
	}

	/** 혜택을 없앤다. 받던 사람들은 다음 사용부터 이 혜택을 쓰지 못한다(계정과 이미 쓴 기록은 그대로) */
	@Transactional
	public void delete(Long privilegeId) {
		privilegeRepository.delete(find(privilegeId));
		log.info("혜택 삭제 privilegeId={}", privilegeId);
	}

	@Transactional(readOnly = true)
	public List<PrivilegeMemberRow> members(Long privilegeId) {
		return find(privilegeId).getMembers().stream()
				.sorted(Comparator.comparing(User::getStudentNo))
				.map(PrivilegeMemberRow::of)
				.toList();
	}

	@Transactional
	public void removeMember(Long privilegeId, Long userId) {
		Privilege p = find(privilegeId);
		p.getMembers().removeIf(u -> u.getId().equals(userId));
		log.info("혜택에서 뺌 privilegeId={} userId={}", privilegeId, userId);
	}

	public Privilege find(Long privilegeId) {
		return privilegeRepository.findById(privilegeId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "혜택을 찾을 수 없습니다."));
	}

	private LocalDate today() {
		return LocalDate.now(clock.withZone(UserService.SEOUL));
	}

	private static String blank(String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}
}
