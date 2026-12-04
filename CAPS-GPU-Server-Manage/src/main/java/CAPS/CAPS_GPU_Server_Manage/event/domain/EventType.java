package CAPS.CAPS_GPU_Server_Manage.event.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 이벤트의 종류. 종류에 따라 심각도와 사용자 알림 여부가 정해진다. 기록하는 쪽은 종류와 대상만 전달한다.
 * 사용자 알림인 종류는 대상 사용자의 알림 화면에도 표시되고, 아닌 종류는 관리자의 이벤트 화면에만 표시된다.
 */
@Schema(enumAsRef = true, description = """
		이벤트의 종류. 인스턴스 이벤트 다섯 가지와 `CREDIT_LOW`는 대상 사용자의 알림으로도 표시되고, 나머지는 관리자의 이벤트 피드에만 표시된다.

		- `INSTANCE_REJECTED`: 자리가 없어 거절됨
		- `INSTANCE_START_FAILED`: 시작 실패
		- `INSTANCE_TERMINATED`: 실행 중에 비정상 종료됨
		- `INSTANCE_FORCE_STOPPED`: 관리자가 강제 종료함
		- `INSTANCE_LOST`: 장비가 없어져 상실됨
		- `NODE_OFFLINE`: 장비의 보고가 끊김
		- `NODE_ONLINE`: 끊겼던 장비의 보고가 재개됨
		- `NODE_CALIBRATED`: 측정이 끝남
		- `NODE_CALIBRATION_FAILED`: 측정 실패
		- `NODE_CONNECTED`: 등록되지 않은 서버가 처음 연결됨
		- `NODE_UPDATE_STARTED`: 장비가 자동 업데이트를 시작함(그동안 새 인스턴스를 배치하지 않음)
		- `NODE_UPDATED`: 자동 업데이트를 마침
		- `NODE_UPDATE_FAILED`: 업데이트 뒤의 점검에 실패함(관리자가 해제할 때까지 배치하지 않음)
		- `RUNNER_RELEASE_APPROVED`: 관리자가 Runner 릴리스를 승인함
		- `CREDIT_LOW`: 크레딧이 곧 소진됨
		- `USER_SIGNUP_REQUESTED`: 가입 신청이 들어옴
		- `SIGNIN_PAUSED`: 비밀번호를 여러 번 틀려 계정의 로그인을 잠시 멈춤(대상 사용자의 알림으로도 표시)
		- `ACCESS_ENDING`: 계정의 이용 기간이 곧 끝남(2026-11-30까지 쓰던 기능. 지금은 남기지 않고 지난 기록만 있다)
		- `RUN_TIME_WARNING`: 실행 시간 제한이나 자동 중지 설정으로 곧 중지됨(대상 사용자의 알림으로도 표시)
		- `RUN_TIME_STOPPED`: 실행 시간 제한이나 자동 중지 설정으로 중지함(대상 사용자의 알림으로도 표시)
		- `SSH_KEY_EXPIRING`: SSH 키의 사용 기간이 곧 끝남(대상 사용자의 알림으로도 표시)
		- `SSH_KEY_EXPIRED`: SSH 키의 사용 기간이 끝남(대상 사용자의 알림으로도 표시)
		- `CREDIT_STOPPED`: 크레딧을 다 써서 인스턴스를 중지함(대상 사용자의 알림으로도 표시)
		- `USER_DELETED`: 관리자가 계정을 삭제함""")
public enum EventType {

	/** 자리가 없어 거절됨 */
	INSTANCE_REJECTED(Severity.WARNING, true),
	/** 시작 실패(초기화 실패, Runner 무응답) */
	INSTANCE_START_FAILED(Severity.CRITICAL, true),
	/** 실행 중에 비정상 종료됨(HOST_OOM, KILLED, VRAM_OVERUSE, DISK_OVERUSE) */
	INSTANCE_TERMINATED(Severity.WARNING, true),
	/** 관리자가 강제 종료함 */
	INSTANCE_FORCE_STOPPED(Severity.WARNING, true),
	/** 장비가 재부팅되거나 꺼지거나 회수되어 상실됨 */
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
	/** 장비가 자동 업데이트를 시작함 */
	NODE_UPDATE_STARTED(Severity.INFO, false),
	/** 자동 업데이트를 마침 */
	NODE_UPDATED(Severity.INFO, false),
	/** 업데이트 뒤의 점검에 실패함 */
	NODE_UPDATE_FAILED(Severity.WARNING, false),
	/** 관리자가 Runner 릴리스를 승인함 */
	RUNNER_RELEASE_APPROVED(Severity.INFO, false),
	/** 크레딧이 곧 소진됨 */
	CREDIT_LOW(Severity.WARNING, true),
	/** 가입 신청이 들어옴. 신청을 거절하면 계정이 삭제되므로 대상 사용자를 지정하지 않는다 */
	USER_SIGNUP_REQUESTED(Severity.INFO, false),
	/** 비밀번호를 여러 번 틀려 계정의 로그인을 잠시 멈춤. 계정 주인에게 알린다 */
	SIGNIN_PAUSED(Severity.WARNING, true),
	/** 계정의 이용 기간이 곧 끝남(14일, 3일 전). 계정 주인에게 알린다 */
	ACCESS_ENDING(Severity.WARNING, true),
	/** 실행 시간 제한이나 자동 중지 설정으로 곧 중지됨 */
	RUN_TIME_WARNING(Severity.WARNING, true),
	/** 실행 시간 제한이나 자동 중지 설정으로 중지함 */
	RUN_TIME_STOPPED(Severity.INFO, true),
	/** 크레딧을 다 써서 인스턴스를 중지함 */
	CREDIT_STOPPED(Severity.WARNING, true),
	/** 관리자가 계정을 삭제함. 계정이 없어지므로 대상 사용자를 지정하지 않는다 */
	USER_DELETED(Severity.INFO, false),
	/** SSH 키의 사용 기간이 곧 끝남(7일 전). 키의 주인에게 알린다 */
	SSH_KEY_EXPIRING(Severity.WARNING, true),
	/** SSH 키의 사용 기간이 끝나 접속에 쓰이지 않음. 키의 주인에게 알린다 */
	SSH_KEY_EXPIRED(Severity.WARNING, true),
	/** 연구실 크레딧이 곧 소진됨. 연구실이 내는 인스턴스를 실행 중인 구성원과 책임자에게 알린다 */
	LAB_CREDIT_LOW(Severity.WARNING, true),
	/** 구성원이 연구실 크레딧의 주간 한도에 곧 닿음. 그 구성원에게 알린다 */
	LAB_LIMIT_LOW(Severity.WARNING, true),
	/** 연구실이 더 낼 수 없어 인스턴스를 중지함(크레딧 소진, 주간 한도, 구성원에서 빠짐) */
	LAB_CREDIT_STOPPED(Severity.WARNING, true),
	/** 연구실에 초대받음. 초대받은 사람에게 알린다 */
	LAB_INVITED(Severity.INFO, true),
	/** 연구실 구성원에서 빠짐. 그 사람에게 알린다 */
	LAB_MEMBER_REMOVED(Severity.WARNING, true);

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
