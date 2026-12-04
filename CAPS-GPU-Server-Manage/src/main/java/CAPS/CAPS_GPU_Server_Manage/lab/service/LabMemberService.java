package CAPS.CAPS_GPU_Server_Manage.lab.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.repository.CreditTransactionRepository;
import CAPS.CAPS_GPU_Server_Manage.credit.service.LabCreditService;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.DbConstraints;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.LabInvitation;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.LabInvitationStatus;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabInviteRequest;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabLimitRequest;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabUsageRow;
import CAPS.CAPS_GPU_Server_Manage.lab.dto.MyLabResponse;
import CAPS.CAPS_GPU_Server_Manage.lab.repository.LabInvitationRepository;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 연구실의 구성원과 책임자(TF장 정상원, 2026-12-03 K). 한 사람은 한 연구실에만 속한다.
 * 책임자(users.lab_head, 한 연구실에 여러 명일 수 있다)는 학번으로 초대하고, 구성원을 제외하고, 구성원의 주간 한도를 정하고, 책임자 역할을 다른 구성원에게 위임한다.
 * 책임자의 지정과 해제는 관리자가 한다(관리자 콘솔의 사용자 수정). 책임자가 졸업하거나 휴면이 되어도 관리자가 다른 사람을 지정할 수 있다.
 * 초대받은 사람은 자기 콘솔에서 수락하거나 거절한다. 초대는 7일 동안 열려 있다.
 * 구성원에서 빠지면(제외, 다른 연구실로 옮김, 관리자의 소속 변경) 연구실 크레딧으로 실행 중인 인스턴스는 1시간 뒤에 중지된다(instance.pay_ends_at, LabPayStopJob).
 * 홈은 그대로 남는다. 책임자와 구성원의 행을 함께 잠글 때는 id가 작은 쪽부터 잠근다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LabMemberService {

	/** 초대가 열려 있는 기간 */
	static final Duration INVITATION_TTL = Duration.ofDays(7);

	/** 구성원에서 빠진 뒤 연구실 크레딧으로 실행 중인 인스턴스가 중지되기까지의 시간 */
	static final Duration PAY_GRACE = Duration.ofHours(1);

	/** 한 연구실이 열어 둘 수 있는 초대의 수 */
	private static final int MAX_OPEN_INVITATIONS = 50;

	private final UserService userService;
	private final UserRepository userRepository;
	private final LabInvitationRepository invitationRepository;
	private final LabCreditService labCreditService;
	private final CreditTransactionRepository creditTransactionRepository;
	private final InstanceRepository instanceRepository;
	private final EventService eventService;
	private final AppProperties properties;
	private final Clock clock;

	/** 내 연구실: 이번 주 크레딧, 책임자, 내 한도와 사용량, 받은 초대. 책임자에게는 구성원과 보낸 초대도 반환한다 */
	@Transactional(readOnly = true)
	public MyLabResponse mine(Long userId) {
		User me = userService.findById(userId);
		Instant now = clock.instant();
		List<MyLabResponse.Received> received = invitationRepository
				.findByUserIdAndStatusOrderByIdDesc(userId, LabInvitationStatus.PENDING).stream()
				.filter(invitation -> invitation.isOpenAt(now))
				.map(MyLabResponse.Received::from)
				.toList();
		Lab lab = me.getLab();
		if (lab == null) {
			return MyLabResponse.none(received);
		}
		LabCreditService.Budget budget = labCreditService.budget(lab, now);
		List<User> all = userRepository.findByLabIdOrderByLabHeadDescNameAscIdAsc(lab.getId());
		List<MyLabResponse.Person> heads = all.stream().filter(User::isLabHead).map(MyLabResponse.Person::from).toList();
		List<MyLabResponse.Member> members = null;
		List<MyLabResponse.Invitation> invitations = null;
		if (me.isLabHead()) {
			Map<Long, Long> running = instanceRepository.findPaidByLab(lab.getId(), InstanceStatus.ACTIVE).stream()
					.collect(Collectors.groupingBy(instance -> instance.getUser().getId(), Collectors.counting()));
			members = all.stream()
					.map(user -> new MyLabResponse.Member(user.getId(), user.getStudentNo(), user.getName(),
							user.isLabHead(), user.getLabWeeklyLimit(), budget.usedBy(user.getId()),
							running.getOrDefault(user.getId(), 0L).intValue()))
					.toList();
			invitations = invitationRepository.findByLabIdAndStatusOrderByIdDesc(lab.getId(), LabInvitationStatus.PENDING)
					.stream()
					.filter(invitation -> invitation.isOpenAt(now))
					.map(MyLabResponse.Invitation::from)
					.toList();
		}
		return new MyLabResponse(LabRef.from(lab), me.isLabHead(), heads, budget.weekly(), budget.used(),
				budget.remaining(), budget.resetsOn(), budget.burnRatePerHour(), budget.hoursLeft(),
				properties.credit().enforce(), me.getLabWeeklyLimit(), budget.usedBy(userId),
				budget.availableTo(userId, me.getLabWeeklyLimit()), members, invitations, received);
	}

	/** 연구실 크레딧의 사용 내역. 최신순이다. 책임자는 연구실 전체를, 구성원은 자신의 것만 본다 */
	@Transactional(readOnly = true)
	public PageResponse<LabUsageRow> usage(Long userId, Pageable pageable) {
		User me = userService.findById(userId);
		if (me.getLab() == null) {
			throw new ApiException(ErrorCode.NOT_FOUND, "소속 연구실이 없습니다.");
		}
		return PageResponse.from(creditTransactionRepository
				.findByLabId(me.getLab().getId(), me.isLabHead() ? null : userId, pageable).map(LabUsageRow::from));
	}

	/** 책임자가 구성원의 주간 한도를 정한다. null이면 제한 없음이다. 책임자 자신과 다른 책임자에게도 정할 수 있다 */
	@Transactional
	public void setLimit(Long headId, Long memberId, LabLimitRequest request) {
		Pair pair = lockHeadAndMember(headId, memberId);
		pair.member().changeLabWeeklyLimit(request.weeklyLimit());
		log.info("연구실 주간 한도 변경 labId={} userId={} limit={} headId={}", pair.head().getLab().getId(), memberId,
				pair.member().getLabWeeklyLimit(), headId);
	}

	/** 책임자 역할을 다른 구성원에게 위임한다. 위임한 사람은 구성원으로 남는다 */
	@Transactional
	public void handOver(Long headId, Long memberId) {
		if (headId.equals(memberId)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "다른 구성원을 선택해 주세요.");
		}
		Pair pair = lockHeadAndMember(headId, memberId);
		pair.member().appointLabHead(true);
		pair.head().appointLabHead(false);
		log.info("연구실 책임자 위임 labId={} from={} to={}", pair.head().getLab().getId(), headId, memberId);
	}

	/**
	 * 책임자가 구성원을 제외한다. 책임자(자신 포함)는 제외할 수 없다: 역할을 위임하거나 관리자가 해제한 뒤에 할 수 있다.
	 * 제외한 사람이 연구실 크레딧으로 실행 중인 인스턴스는 1시간 뒤에 중지된다. 홈은 그대로 남는다.
	 */
	@Transactional
	public void remove(Long headId, Long memberId) {
		Pair pair = lockHeadAndMember(headId, memberId);
		User member = pair.member();
		if (member.isLabHead()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "책임자는 제외할 수 없습니다. 책임자 역할을 위임한 뒤에 하거나 관리자에게 요청해 주세요.");
		}
		Lab lab = pair.head().getLab();
		leave(member, null, headId);
		log.info("연구실 구성원 제외 labId={} userId={} headId={}", lab.getId(), memberId, headId);
	}

	/**
	 * 잠근 사용자의 소속을 to로 바꾼다(to가 null이면 소속 없음). 전에 속한 연구실이 내던 인스턴스는 1시간 뒤에 중지되게 하고, 그 사람에게 알린다.
	 * actorId는 처리한 사람(책임자, 관리자, 자신)이다. 자신이 옮긴 것이면 중지될 인스턴스가 있을 때만 알린다.
	 */
	@Transactional
	public void leave(User locked, Lab to, Long actorId) {
		Lab from = locked.getLab();
		if (from != null) {
			boolean stops = false;
			Instant payEndsAt = clock.instant().plus(PAY_GRACE);
			for (Instance instance : instanceRepository.findByUserIdAndStatusIn(locked.getId(), InstanceStatus.ACTIVE)) {
				// 요율이 0인 인스턴스는 연구실이 내는 것이 없으므로 그대로 둔다
				if (instance.getPaidLab() != null && instance.getPayEndsAt() == null
						&& instance.getCreditPerHour().signum() > 0) {
					instance.endLabPayAt(payEndsAt);
					stops = true;
				}
			}
			if (stops || !locked.getId().equals(actorId)) {
				eventService.recordLabMemberRemoved(locked, from, stops, actorId);
			}
		}
		locked.changeLab(to);
	}

	/**
	 * 책임자가 학번으로 초대한다. 사용 중(ACTIVE)인 계정만 초대할 수 있고, 없는 학번과 사용 중이 아닌 계정은 같은 오류(404)로 답한다.
	 * 이미 구성원이면 409 LAB_ALREADY_MEMBER, 열려 있는 초대가 있으면 409 LAB_INVITATION_DUPLICATED다. 기한이 지난 초대는 닫고 새로 만든다.
	 */
	@Transactional
	public MyLabResponse.Invitation invite(Long headId, LabInviteRequest request) {
		User head = requireHead(userService.findById(headId));
		Lab lab = head.getLab();
		User target = userRepository.findByStudentNo(request.studentNo().strip())
				.filter(user -> user.getStatus() == UserStatus.ACTIVE)
				.orElseThrow(() -> new ApiException(ErrorCode.LAB_INVITEE_NOT_FOUND));
		if (target.getLab() != null && target.getLab().getId().equals(lab.getId())) {
			throw new ApiException(ErrorCode.LAB_ALREADY_MEMBER);
		}
		Instant now = clock.instant();
		List<LabInvitation> pending = invitationRepository.findByLabIdAndStatusOrderByIdDesc(lab.getId(),
				LabInvitationStatus.PENDING);
		int open = 0;
		for (LabInvitation one : pending) {
			if (!one.isOpenAt(now)) {
				one.close(LabInvitationStatus.EXPIRED, now);
			} else if (one.getUser().getId().equals(target.getId())) {
				throw new ApiException(ErrorCode.LAB_INVITATION_DUPLICATED);
			} else {
				open++;
			}
		}
		if (open >= MAX_OPEN_INVITATIONS) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED,
					"대기 중인 초대는 %d개까지 둘 수 있습니다. 먼저 다른 초대를 취소해 주세요.".formatted(MAX_OPEN_INVITATIONS));
		}
		// 기한이 지난 초대를 닫은 것을 먼저 반영해야 유니크 제약(대기 중인 초대는 하나)에 걸리지 않는다
		invitationRepository.flush();
		LabInvitation invitation;
		try {
			invitation = invitationRepository
					.saveAndFlush(LabInvitation.of(lab, target, head, now, now.plus(INVITATION_TTL)));
		} catch (DataIntegrityViolationException e) {
			if (DbConstraints.isUniqueViolation(e)) {
				throw new ApiException(ErrorCode.LAB_INVITATION_DUPLICATED);
			}
			throw e;
		}
		eventService.recordLabInvited(target, lab, invitation.getId(), headId);
		log.info("연구실 초대 labId={} userId={} invitationId={} headId={}", lab.getId(), target.getId(),
				invitation.getId(), headId);
		return MyLabResponse.Invitation.from(invitation);
	}

	/** 책임자가 보낸 초대를 취소한다 */
	@Transactional
	public void cancelInvitation(Long headId, Long invitationId) {
		User head = requireHead(userService.findById(headId));
		LabInvitation invitation = invitationRepository.findById(invitationId)
				.filter(one -> one.getLab().getId().equals(head.getLab().getId()))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "초대를 찾을 수 없습니다."));
		if (invitation.getStatus() != LabInvitationStatus.PENDING) {
			throw new ApiException(ErrorCode.LAB_INVITATION_CLOSED);
		}
		invitation.close(LabInvitationStatus.CANCELED, clock.instant());
		log.info("연구실 초대 취소 labId={} invitationId={} headId={}", head.getLab().getId(), invitationId, headId);
	}

	/**
	 * 초대를 수락해 그 연구실의 구성원이 된다. 다른 연구실에 속해 있었으면 옮긴다(전 연구실이 내던 인스턴스는 1시간 뒤에 중지된다).
	 * 책임자는 옮길 수 없다(409 LAB_HEAD_CANNOT_MOVE): 연구실에 책임자가 없어지지 않게, 먼저 역할을 위임해야 한다.
	 */
	@Transactional
	public void accept(Long userId, Long invitationId) {
		User user = userService.lock(userId);
		LabInvitation invitation = received(userId, invitationId);
		Instant now = clock.instant();
		Lab lab = invitation.getLab();
		boolean member = user.getLab() != null && user.getLab().getId().equals(lab.getId());
		if (!member) {
			if (user.isLabHead()) {
				throw new ApiException(ErrorCode.LAB_HEAD_CANNOT_MOVE);
			}
			leave(user, lab, userId);
		}
		invitation.close(LabInvitationStatus.ACCEPTED, now);
		log.info("연구실 초대 수락 labId={} userId={} invitationId={}", lab.getId(), userId, invitationId);
	}

	@Transactional
	public void decline(Long userId, Long invitationId) {
		LabInvitation invitation = received(userId, invitationId);
		invitation.close(LabInvitationStatus.DECLINED, clock.instant());
		log.info("연구실 초대 거절 labId={} userId={} invitationId={}", invitation.getLab().getId(), userId, invitationId);
	}

	/** 내가 받은 열려 있는 초대. 남의 초대는 없는 것과 똑같이 404, 닫혔거나 기한이 지났으면 409 LAB_INVITATION_CLOSED다 */
	private LabInvitation received(Long userId, Long invitationId) {
		LabInvitation invitation = invitationRepository.findById(invitationId)
				.filter(one -> one.getUser().getId().equals(userId))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "초대를 찾을 수 없습니다."));
		if (!invitation.isOpenAt(clock.instant())) {
			throw new ApiException(ErrorCode.LAB_INVITATION_CLOSED);
		}
		return invitation;
	}

	private static User requireHead(User user) {
		if (user.getLab() == null || !user.isLabHead()) {
			throw new ApiException(ErrorCode.FORBIDDEN, "연구실 책임자만 할 수 있습니다.");
		}
		return user;
	}

	private record Pair(User head, User member) {
	}

	/** 책임자와 대상 구성원의 행을 id 순서로 잠그고, 책임자가 맞는지와 둘이 같은 연구실인지 확인한다 */
	private Pair lockHeadAndMember(Long headId, Long memberId) {
		Set<Long> ids = new LinkedHashSet<>(List.of(headId, memberId));
		Map<Long, User> locked = userRepository.findWithLockByIdInOrderByIdAsc(ids).stream()
				.collect(Collectors.toMap(User::getId, Function.identity()));
		User head = locked.get(headId);
		if (head == null) {
			throw new ApiException(ErrorCode.FORBIDDEN, "연구실 책임자만 할 수 있습니다.");
		}
		requireHead(head);
		User member = locked.get(memberId);
		if (member == null || member.getLab() == null || !member.getLab().getId().equals(head.getLab().getId())) {
			throw new ApiException(ErrorCode.NOT_FOUND, "연구실 구성원을 찾을 수 없습니다.");
		}
		return new Pair(head, member);
	}
}
