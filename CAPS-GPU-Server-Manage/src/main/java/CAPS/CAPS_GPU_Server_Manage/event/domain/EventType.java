package CAPS.CAPS_GPU_Server_Manage.event.domain;

/**
 * 이벤트의 종류(ERD 4.5). 종류에 따라 심각도와 사용자 알림 여부가 정해진다. 기록하는 쪽은 종류와 대상만 전달한다.
 * 사용자 알림인 종류는 대상 사용자의 알림 화면에도 표시되고, 아닌 종류는 관리자의 이벤트 화면에만 표시된다.
 */
public enum EventType {

	/** 자리가 없어 거절됨 */
	INSTANCE_REJECTED(Severity.WARNING, true),
	/** 시작 실패(초기화 실패, Runner 무응답) */
	INSTANCE_START_FAILED(Severity.CRITICAL, true),
	/** 실행 중에 비정상 종료됨(HOST_OOM, KILLED, VRAM_OVERUSE) */
	INSTANCE_TERMINATED(Severity.WARNING, true),
	/** 관리자가 강제 종료함 */
	INSTANCE_FORCE_STOPPED(Severity.WARNING, true),
	/** 장비가 사라져 상실됨 */
	INSTANCE_LOST(Severity.CRITICAL, true),
	/** 장비의 보고가 끊김 */
	NODE_OFFLINE(Severity.CRITICAL, false),
	/** 끊겼던 장비의 보고가 재개됨 */
	NODE_ONLINE(Severity.INFO, false),
	/** 측정이 끝남 */
	NODE_CALIBRATED(Severity.INFO, false),
	/** 측정 실패 */
	NODE_CALIBRATION_FAILED(Severity.WARNING, false),
	/** 등록되지 않은 서버가 처음 연결됨 */
	NODE_CONNECTED(Severity.INFO, false),
	/** 크레딧이 곧 소진됨 */
	CREDIT_LOW(Severity.WARNING, true),
	/** 가입 신청이 들어옴. 신청을 거절하면 계정이 삭제되므로 대상 사용자를 지정하지 않는다 */
	USER_SIGNUP_REQUESTED(Severity.INFO, false);

	private final Severity severity;
	private final boolean userNotification;

	EventType(Severity severity, boolean userNotification) {
		this.severity = severity;
		this.userNotification = userNotification;
	}

	public Severity severity() {
		return severity;
	}

	/** 대상 사용자의 알림으로도 표시되는 종류인지 */
	public boolean isUserNotification() {
		return userNotification;
	}
}
