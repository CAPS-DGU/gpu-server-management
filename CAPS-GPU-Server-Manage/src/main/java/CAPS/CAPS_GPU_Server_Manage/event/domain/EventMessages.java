package CAPS.CAPS_GPU_Server_Manage.event.domain;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;

/**
 * 이벤트의 문구. 화면에 그대로 표시되는 문장은 여기 한 곳에만 둔다.
 * 인스턴스가 끝날 때의 알림 문장은 종료 사유마다 정해 둔 것이고, Runner가 보낸 메시지를 넣지 않는다.
 * Runner의 메시지는 이벤트의 payload(관리자만 조회)와 인스턴스의 end_message에 남고, 둘 다 관리자만 조회할 수 있다.
 * 장비 이벤트의 문장은 "{장비 이름} {일어난 일}: {추가 정보}" 형식으로 작성한다(추가 정보가 없으면 쌍점부터 생략한다).
 */
public final class EventMessages {

	private EventMessages() {
	}

	/** 인스턴스가 끝날 때의 이벤트(거절, 시작 실패, 비정상 종료, 상실)를 소유자에게 알리는 문장. 종류와 종료 사유에 따라 정해진다. */
	public static String instanceEnded(EventType type, EndReason endReason) {
		return switch (type) {
			case INSTANCE_REJECTED -> "빈 자리가 없어 인스턴스를 시작하지 못했습니다.";
			case INSTANCE_START_FAILED -> endReason == EndReason.RUNNER_TIMEOUT
					? "인스턴스를 시작하지 못했습니다. 장비가 응답하지 않았습니다."
					: "인스턴스를 시작하지 못했습니다. 컨테이너를 준비하는 중에 오류가 발생했습니다.";
			case INSTANCE_TERMINATED -> terminated(endReason);
			case INSTANCE_LOST -> "장비와 연결이 끊겨 인스턴스가 종료되었습니다.";
			default -> throw new IllegalArgumentException("instanceEnded가 다루는 이벤트 종류가 아니다: " + type);
		};
	}

	/** 실행 중에 비정상 종료된 원인. 플랫폼의 종료 요청 없이 컨테이너가 종료된 경우(KILLED)는 원인을 알 수 없어 종료된 사실만 적는다 */
	private static String terminated(EndReason endReason) {
		if (endReason == EndReason.HOST_OOM) {
			return "메모리(RAM)를 너무 많이 사용해 인스턴스가 종료되었습니다.";
		}
		if (endReason == EndReason.VRAM_OVERUSE) {
			return "GPU 메모리 사용량이 배정된 크기를 초과해 인스턴스가 종료되었습니다.";
		}
		if (endReason == EndReason.DISK_OVERUSE) {
			return "시스템 디스크 사용량이 한도를 넘어 인스턴스가 종료되었습니다. 홈의 파일은 그대로 있습니다.";
		}
		return "인스턴스가 종료되었습니다.";
	}

	/** 강제 종료. 관리자가 입력한 사유는 소유자에게 표시되는 내용이라 문장에 넣는다 */
	public static String runTimeWarning(long minutes, long hours, boolean own) {
		return (own ? "자동 중지 설정(%d시간)에 따라 %d분 뒤에 인스턴스가 중지됩니다. 작업을 저장해 두세요. 홈의 파일은 그대로 있습니다."
				: "실행 시간 제한(%d시간)에 따라 %d분 뒤에 인스턴스가 중지됩니다. 작업을 저장해 두세요. 홈의 파일은 그대로 있습니다.").formatted(hours, minutes);
	}

	public static String runTimeStopped(long hours, boolean own) {
		return (own ? "자동 중지 설정(%d시간)에 따라 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 다시 시작할 수 있습니다."
				: "실행 시간 제한(%d시간)에 따라 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 다시 시작할 수 있습니다.").formatted(hours);
	}

	public static String instanceForceStopped(String reason) {
		return "관리자가 인스턴스를 종료했습니다. 사유: " + reason;
	}

	/** 키의 이름은 적지 않는다. 어느 키인지는 SSH 키 화면에 나온다 */
	public static String sshKeyExpiring(long days) {
		return "등록한 SSH 키의 사용 기간이 " + days + "일 뒤에 끝납니다. 끝나기 전에 새 키를 만들어 등록해 주세요.";
	}

	public static String sshKeyExpired(boolean anyLeft) {
		return anyLeft ? "등록한 SSH 키의 사용 기간이 끝났습니다. 이 키로는 더 이상 접속할 수 없습니다."
				: "등록한 SSH 키의 사용 기간이 끝났습니다. 쓸 수 있는 키가 없으므로 SSH로 접속하려면 새 키를 만들어 등록해 주세요.";
	}

	/** stops는 크레딧을 다 쓰면 플랫폼이 인스턴스를 중지하는지(크레딧 강제가 켜져 있는지)다 */
	public static String creditLow(boolean stops) {
		return stops ? "크레딧이 1시간 안에 소진됩니다. 모두 소진되면 실행 중인 인스턴스가 중지됩니다. 홈의 파일은 그대로 있습니다."
				: "크레딧이 1시간 안에 소진됩니다.";
	}
	public static String labCreditLow(String labName) {
		return "%s의 이번 주 크레딧이 1시간 안에 소진됩니다. 모두 소진되면 연구실 크레딧으로 실행 중인 인스턴스가 중지됩니다. 홈의 파일은 그대로 있습니다."
				.formatted(labName);
	}

	public static String labLimitLow(String labName) {
		return "%s 크레딧의 내 주간 한도에 1시간 안에 도달합니다. 도달하면 연구실 크레딧으로 실행 중인 인스턴스가 중지됩니다. 홈의 파일은 그대로 있습니다."
				.formatted(labName);
	}

	/** 인스턴스의 end_message에도 기록하는 문장이다(소유자에게 표시된다) */
	public static String labStopped(CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason reason) {
		return switch (reason) {
			case LAB_LIMIT_REACHED -> "연구실 크레딧의 내 주간 한도를 모두 사용해 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 내 크레딧으로 다시 시작할 수 있습니다.";
			case LAB_REMOVED -> "연구실 구성원에서 빠져 연구실 크레딧으로 실행하던 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 내 크레딧으로 다시 시작할 수 있습니다.";
			default -> "이번 주 연구실 크레딧이 모두 소진되어 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 내 크레딧으로 다시 시작할 수 있습니다.";
		};
	}

	public static String labInvited(String labName) {
		return "%s에서 초대를 보냈습니다. 연구실 화면에서 수락하거나 거절할 수 있습니다.".formatted(labName);
	}

	/** stops는 연구실 크레딧으로 실행 중인 인스턴스가 있어 1시간 뒤에 중지되는지다 */
	public static String labMemberRemoved(String labName, boolean stops) {
		return stops ? "%s 구성원에서 빠졌습니다. 연구실 크레딧으로 실행 중인 인스턴스는 1시간 뒤에 중지됩니다. 홈의 파일은 그대로 있습니다.".formatted(labName)
				: "%s 구성원에서 빠졌습니다.".formatted(labName);
	}

	/** 인스턴스의 end_message에도 기록하는 문장이다(소유자에게 표시된다) */
	public static String creditStopped() {
		return "크레딧이 모두 소진되어 인스턴스를 중지했습니다. 홈의 파일은 그대로 있고, 크레딧을 받으면 다시 시작할 수 있습니다.";
	}

	public static String nodeOffline(String nodeName, int offlineSeconds) {
		return "%s 보고 끊김: %d초 넘게 보고 없음".formatted(nodeName, offlineSeconds);
	}

	public static String nodeUpdateStarted(String nodeName) {
		return "%s 자동 업데이트 시작".formatted(nodeName);
	}

	public static String nodeUpdated(String nodeName, String runnerVersion, String note) {
		String done = runnerVersion == null ? "%s 자동 업데이트 완료".formatted(nodeName)
				: "%s 자동 업데이트 완료(Runner %s)".formatted(nodeName, runnerVersion);
		return note == null ? done : "%s. 확인 필요: %s".formatted(done, note);
	}

	public static String nodeUpdateFailed(String nodeName, String reason) {
		return reason == null ? "%s 자동 업데이트 실패".formatted(nodeName)
				: "%s 자동 업데이트 실패: %s".formatted(nodeName, reason);
	}

	public static String runnerReleaseApproved(String version) {
		return "Runner 릴리스 승인: %s".formatted(version);
	}

	public static String nodeOnline(String nodeName) {
		return "%s 보고 재개".formatted(nodeName);
	}

	public static String nodeConnected(String nodeName) {
		return "%s 연결: 등록 대기".formatted(nodeName);
	}

	public static String nodeCalibrated(String nodeName, int gpus) {
		return "%s 측정 완료: 그래픽카드 %d장".formatted(nodeName, gpus);
	}

	/** Runner가 보낸 오류 내용은 문장에 넣지 않고 상세 정보(payload)에 남긴다 */
	public static String nodeCalibrationFailed(String nodeName) {
		return "%s 측정 실패".formatted(nodeName);
	}

	/** 신청을 거절하면 계정이 삭제되므로, 누구의 신청이었는지를 문장에 남겨 둔다 */
	public static String signupRequested(String studentNo, String name) {
		return "가입 신청: %s %s".formatted(studentNo, name);
	}

	/** 계정이 없어지므로, 어느 계정이었는지를 학번으로 문장에 남겨 둔다. 이름은 남기지 않는다 */
	public static String userDeleted(String studentNo) {
		return "계정 삭제: %s".formatted(studentNo);
	}
	public static String signinPaused(String studentNo, long minutes) {
		return "%s 계정의 비밀번호가 여러 번 틀려 로그인을 %d분 동안 멈췄습니다".formatted(studentNo, minutes);
	}
}
