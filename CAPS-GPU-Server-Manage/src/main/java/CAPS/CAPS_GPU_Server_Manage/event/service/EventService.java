package CAPS.CAPS_GPU_Server_Manage.event.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventMessages;
import CAPS.CAPS_GPU_Server_Manage.event.domain.EventType;
import CAPS.CAPS_GPU_Server_Manage.event.dto.AdminEventRow;
import CAPS.CAPS_GPU_Server_Manage.event.dto.EventSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.event.repository.EventRepository;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.CalibrationReport;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;

/**
 * 이벤트: 기록과 관리자의 이벤트 피드.
 * 기록은 호출한 쪽의 트랜잭션 안에서 한다. 상태 변경이 롤백되면 이벤트도 남지 않는다.
 * 호출하는 쪽은 종류와 대상만 전달하고, 심각도는 종류가, 문장은 EventMessages가 정한다.
 * auth와 instance 도메인의 Service가 이 클래스를 호출한다. 의존이 순환하지 않게 여기서는 다른 도메인의 Service를 호출하지 않고, UserService가 필요한 알림 읽음 처리는 NotificationService에 둔다.
 * 로그에는 종류와 id만 남기고 문장과 상세 정보는 남기지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventService {

	private final EventRepository eventRepository;
	private final ObjectMapper objectMapper;
	private final Clock clock;

	/**
	 * 인스턴스가 끝날 때의 이벤트(거절, 시작 실패, 비정상 종료, 상실)를 남기고 소유자에게 알린다. 인스턴스가 끝나는 상태 전이와 같은 트랜잭션에서 호출된다.
	 * 소유자에게는 종료 사유마다 정해 둔 문장을 전달한다. Runner가 보낸 메시지(end_message)는 알림 문장에 넣지 않고 이벤트의 상세 정보(payload)에 담는다.
	 */
	@Transactional
	public void recordInstanceEnded(EventType type, Instance instance) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("endReason", instance.getEndReason());
		if (instance.getEndMessage() != null) {
			payload.put("endMessage", instance.getEndMessage());
		}
		save(type, nodeOf(instance), instance, instance.getUser(),
				EventMessages.instanceEnded(type, instance.getEndReason()), payload);
	}

	/** 실행 시간 제한이나 자동 중지 설정(own)으로 곧 중지된다고 소유자에게 알린다 */
	@Transactional
	public void recordRunTimeWarning(Instance instance, long minutes, long hours, boolean own) {
		save(EventType.RUN_TIME_WARNING, nodeOf(instance), instance, instance.getUser(), EventMessages.runTimeWarning(minutes, hours, own),
				Map.of("minutes", minutes, "hours", hours, "own", own));
	}

	@Transactional
	public void recordRunTimeStopped(Instance instance, long hours, boolean own) {
		save(EventType.RUN_TIME_STOPPED, nodeOf(instance), instance, instance.getUser(), EventMessages.runTimeStopped(hours, own),
				Map.of("hours", hours, "own", own));
	}

	/** 관리자의 강제 종료 접수를 남기고 소유자에게 알린다. 관리자가 입력한 사유(end_message)는 소유자에게 표시되는 문장에 포함된다. */
	@Transactional
	public void recordInstanceForceStopped(Instance instance, Long adminId) {
		save(EventType.INSTANCE_FORCE_STOPPED, nodeOf(instance), instance, instance.getUser(),
				EventMessages.instanceForceStopped(instance.getEndMessage()), Map.of("adminId", adminId));
	}

	/** 장비의 보고가 끊겼다. offlineSeconds는 끊겼다고 판정한 기준(초)이다. */
	@Transactional
	public void recordNodeOffline(Node node, int offlineSeconds) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("lastHeartbeatAt", node.getLastHeartbeatAt());
		payload.put("offlineSeconds", offlineSeconds);
		save(EventType.NODE_OFFLINE, node, null, null, EventMessages.nodeOffline(node.getName(), offlineSeconds),
				payload);
	}

	/** 장비가 자동 업데이트를 시작했다. */
	@Transactional
	public void recordNodeUpdateStarted(Node node) {
		save(EventType.NODE_UPDATE_STARTED, node, null, null, EventMessages.nodeUpdateStarted(node.getName()), Map.of());
	}

	/** 장비가 자동 업데이트를 마쳤다. */
	@Transactional
	public void recordNodeUpdated(Node node) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("runnerVersion", node.getRunnerVersion());
		if (node.getUpdateMessage() != null) {
			payload.put("note", node.getUpdateMessage());
		}
		save(EventType.NODE_UPDATED, node, null, null,
				EventMessages.nodeUpdated(node.getName(), node.getRunnerVersion(), node.getUpdateMessage()), payload);
	}

	/** 업데이트 뒤의 점검에 실패했다. */
	@Transactional
	public void recordNodeUpdateFailed(Node node) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("reason", node.getUpdateMessage());
		save(EventType.NODE_UPDATE_FAILED, node, null, null,
				EventMessages.nodeUpdateFailed(node.getName(), node.getUpdateMessage()), payload);
	}

	/** 관리자가 Runner 릴리스를 승인했다. */
	@Transactional
	public void recordRunnerReleaseApproved(String version, Long adminId) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("version", version);
		payload.put("adminId", adminId);
		save(EventType.RUNNER_RELEASE_APPROVED, null, null, null, EventMessages.runnerReleaseApproved(version), payload);
	}

	/** 끊겼던 장비의 보고가 재개되었다. */
	@Transactional
	public void recordNodeOnline(Node node) {
		save(EventType.NODE_ONLINE, node, null, null, EventMessages.nodeOnline(node.getName()),
				Map.of("lastHeartbeatAt", node.getLastHeartbeatAt()));
	}

	/** 등록되지 않은 서버가 처음 연결했다. 관리자 피드에만 남는다. */
	@Transactional
	public void recordNodeConnected(Node node) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("host", node.getHost());
		if (node.getReportedGpus() != null) {
			payload.put("reportedGpus", node.getReportedGpus());
		}
		save(EventType.NODE_CONNECTED, node, null, null, EventMessages.nodeConnected(node.getName()), payload);
	}

	/** 측정이 끝났다. 측정 원본값(Runner의 보고)을 상세 정보에 남긴다. */
	@Transactional
	public void recordNodeCalibrated(Node node, CalibrationReport report) {
		save(EventType.NODE_CALIBRATED, node, null, null,
				EventMessages.nodeCalibrated(node.getName(), report.gpus() == null ? 0 : report.gpus().size()),
				Map.of("report", report));
	}

	/** 측정에 실패했다. Runner가 보낸 오류 내용은 상세 정보에만 남긴다. */
	@Transactional
	public void recordNodeCalibrationFailed(Node node, String error) {
		Map<String, Object> payload = new LinkedHashMap<>();
		if (error != null) {
			payload.put("error", error);
		}
		save(EventType.NODE_CALIBRATION_FAILED, node, null, null, EventMessages.nodeCalibrationFailed(node.getName()),
				payload);
	}

	/** 크레딧이 1시간 안에 소진된다고 사용자에게 알린다. 판정에 사용한 값을 상세 정보에 남긴다. */
	@Transactional
	public void recordCreditLow(User user, BigDecimal balance, BigDecimal burnRatePerHour, BigDecimal hoursLeft,
			boolean stops) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("balance", balance);
		payload.put("burnRatePerHour", burnRatePerHour);
		payload.put("hoursLeft", hoursLeft);
		save(EventType.CREDIT_LOW, null, null, user, EventMessages.creditLow(stops), payload);
	}

	/** SSH 키의 사용 기간이 곧 끝난다고 키의 주인에게 알린다. 키의 이름과 지문은 남기지 않는다 */
	@Transactional
	public void recordSshKeyExpiring(User user, Long keyId, Instant expiresAt, long days) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("keyId", keyId);
		payload.put("expiresAt", expiresAt.toString());
		save(EventType.SSH_KEY_EXPIRING, null, null, user, EventMessages.sshKeyExpiring(days), payload);
	}

	@Transactional
	public void recordSshKeyExpired(User user, Long keyId, Instant expiresAt, boolean anyLeft) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("keyId", keyId);
		payload.put("expiresAt", expiresAt.toString());
		save(EventType.SSH_KEY_EXPIRED, null, null, user, EventMessages.sshKeyExpired(anyLeft), payload);
	}

	/** 연구실 크레딧이 1시간 안에 소진된다고 알린다(연구실이 내는 인스턴스를 실행 중인 구성원과 책임자에게 한 건씩) */
	@Transactional
	public void recordLabCreditLow(User user, CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab, BigDecimal remaining,
			BigDecimal burnRatePerHour, BigDecimal hoursLeft) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("labId", lab.getId());
		payload.put("remaining", remaining);
		payload.put("burnRatePerHour", burnRatePerHour);
		payload.put("hoursLeft", hoursLeft);
		save(EventType.LAB_CREDIT_LOW, null, null, user, EventMessages.labCreditLow(lab.getName()), payload);
	}

	/** 구성원이 연구실 크레딧의 주간 한도에 1시간 안에 닿는다고 그 구성원에게 알린다 */
	@Transactional
	public void recordLabLimitLow(User user, CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab, BigDecimal limit,
			BigDecimal used, BigDecimal hoursLeft) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("labId", lab.getId());
		payload.put("limit", limit);
		payload.put("used", used);
		payload.put("hoursLeft", hoursLeft);
		save(EventType.LAB_LIMIT_LOW, null, null, user, EventMessages.labLimitLow(lab.getName()), payload);
	}

	/** 연구실이 더 낼 수 없어 플랫폼이 인스턴스를 중지했다고 소유자에게 알린다. reason은 중지한 사유(end_reason)다 */
	@Transactional
	public void recordLabCreditStopped(Instance instance, CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason reason) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("labId", instance.getPaidLab() == null ? null : instance.getPaidLab().getId());
		payload.put("reason", reason.name());
		save(EventType.LAB_CREDIT_STOPPED, nodeOf(instance), instance, instance.getUser(), EventMessages.labStopped(reason),
				payload);
	}

	/** 연구실에 초대받았다고 초대받은 사람에게 알린다 */
	@Transactional
	public void recordLabInvited(User user, CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab, Long invitationId, Long invitedBy) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("labId", lab.getId());
		payload.put("invitationId", invitationId);
		payload.put("invitedBy", invitedBy);
		save(EventType.LAB_INVITED, null, null, user, EventMessages.labInvited(lab.getName()), payload);
	}

	/** 연구실 구성원에서 빠졌다고 그 사람에게 알린다. stops는 연구실이 내는 인스턴스가 1시간 뒤에 중지되는지, actorId는 처리한 사람이다 */
	@Transactional
	public void recordLabMemberRemoved(User user, CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab, boolean stops, Long actorId) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("labId", lab.getId());
		payload.put("stops", stops);
		payload.put("actorId", actorId);
		save(EventType.LAB_MEMBER_REMOVED, null, null, user, EventMessages.labMemberRemoved(lab.getName(), stops), payload);
	}

	/** 크레딧을 다 써서 플랫폼이 인스턴스를 중지했다고 소유자에게 알린다 */
	@Transactional
	public void recordCreditStopped(Instance instance) {
		save(EventType.CREDIT_STOPPED, nodeOf(instance), instance, instance.getUser(), EventMessages.creditStopped(), Map.of());
	}

	/**
	 * 가입 신청이 들어왔다. 관리자 피드에만 남는다.
	 * 신청을 거절하면 계정이 삭제되므로 대상 사용자를 지정하지 않고, 신청자의 학번과 이름을 문장과 상세 정보에 넣는다.
	 */
	@Transactional
	public void recordSignupRequested(String studentNo, String name) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("studentNo", studentNo);
		payload.put("name", name);
		save(EventType.USER_SIGNUP_REQUESTED, null, null, null, EventMessages.signupRequested(studentNo, name),
				payload);
	}

	/**
	 * 관리자가 계정을 삭제했다. 관리자 피드에만 남는다. 계정이 없어지므로 대상 사용자를 지정하지 않고 학번만 남긴다.
	 * instances는 함께 지운 인스턴스 기록의 수, homes는 삭제를 요청한 홈의 수다.
	 */
	@Transactional
	public void recordUserDeleted(String studentNo, String name, Long adminId, String adminName, int instances, int homes) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("studentNo", studentNo);
		payload.put("name", name);
		payload.put("adminId", adminId);
		payload.put("adminName", adminName);
		payload.put("instances", instances);
		payload.put("homes", homes);
		save(EventType.USER_DELETED, null, null, null, EventMessages.userDeleted(studentNo), payload);
	}

	/** 삭제하는 계정의 알림과 이벤트(계정이 대상이거나 그 계정의 인스턴스에 관한 것)를 지운다. 지운 수를 반환한다 */
	@Transactional
	public int deleteOf(Long userId) {
		return eventRepository.deleteByUserOrItsInstances(userId);
	}

	/** 비밀번호를 여러 번 틀려 계정의 로그인을 멈췄다. 관리자 피드와 계정 주인의 알림에 남는다 */
	@Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
	public void recordSigninPaused(User user, long minutes) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("minutes", minutes);
		save(EventType.SIGNIN_PAUSED, null, null, user, EventMessages.signinPaused(user.getStudentNo(), minutes), payload);
	}

	/** 관리자의 이벤트 피드. 최신순이다. */
	@Transactional(readOnly = true)
	public PageResponse<AdminEventRow> search(EventSearchCondition condition, Pageable pageable) {
		return PageResponse.from(eventRepository.search(condition, pageable).map(AdminEventRow::from));
	}

	// ── 내부 ──

	private void save(EventType type, Node node, Instance instance, User user, String message,
			Map<String, Object> payload) {
		Event event = eventRepository.save(Event.of(type, node, instance, user, message,
				objectMapper.writeValueAsString(payload), clock.instant()));
		log.info("이벤트 기록 eventId={} type={} nodeId={} instanceId={} userId={}", event.getId(), type,
				node == null ? null : node.getId(), instance == null ? null : instance.getId(),
				user == null ? null : user.getId());
	}

	/** 인스턴스가 배치된 장비. 아직 어느 카드에도 배치되지 않았으면 없다 */
	private static Node nodeOf(Instance instance) {
		return instance.getGpu() == null ? null : instance.getGpu().getNode();
	}
}
