package CAPS.CAPS_GPU_Server_Manage.event.domain;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;

/**
 * 이벤트의 문구. 화면에 그대로 표시되는 문장은 여기 한 곳에만 둔다.
 * 사용자에게 전달하는 문장은 종료 사유마다 정해 둔 것이고, Runner가 보낸 메시지를 넣지 않는다(재시도 횟수 같은 내부 사정이 화면에 표시되지 않게 한다).
 * Runner의 메시지는 이벤트의 payload와 인스턴스의 end_message에 남아 관리자가 볼 수 있다.
 * 관리자 피드에만 남는 문장은 "{대상} {일어난 일}: {추가 정보}" 형식으로 작성한다.
 */
public final class EventMessages {

	private EventMessages() {
	}

	/** 인스턴스 종료 이벤트(거절, 시작 실패, 비정상 종료, 상실)를 소유자에게 알리는 문장. 종류와 종료 사유에 따라 정해진다. */
	public static String instanceEnded(EventType type, EndReason endReason) {
		return switch (type) {
			case INSTANCE_REJECTED -> "빈 자리가 없어 인스턴스를 시작하지 못했습니다.";
			case INSTANCE_START_FAILED -> endReason == EndReason.RUNNER_TIMEOUT
					? "인스턴스를 시작하지 못했습니다. 장비가 응답하지 않았습니다."
					: "인스턴스를 시작하지 못했습니다. GPU 초기화에 실패했습니다.";
			case INSTANCE_TERMINATED -> terminated(endReason);
			case INSTANCE_LOST -> "장비와 연결이 끊겨 인스턴스가 종료되었습니다.";
			default -> throw new IllegalArgumentException("instanceEnded가 다루는 이벤트 종류가 아니다: " + type);
		};
	}

	/** 실행 중에 비정상 종료된 원인. 외부에서 종료시킨 경우(KILLED)는 원인을 알 수 없어 종료된 사실만 적는다 */
	private static String terminated(EndReason endReason) {
		if (endReason == EndReason.HOST_OOM) {
			return "메모리(RAM)를 너무 많이 사용해 인스턴스가 종료되었습니다.";
		}
		if (endReason == EndReason.VRAM_OVERUSE) {
			return "GPU 메모리 사용량이 배정된 크기를 초과해 인스턴스가 종료되었습니다.";
		}
		return "인스턴스가 종료되었습니다.";
	}

	/** 강제 종료. 관리자가 입력한 사유는 소유자에게 표시되는 내용이라 문장에 넣는다 */
	public static String instanceForceStopped(String reason) {
		return "관리자가 인스턴스를 종료했습니다. 사유: " + reason;
	}

	public static String creditLow() {
		return "크레딧이 1시간 안에 소진됩니다.";
	}

	public static String nodeOffline(String nodeName, int offlineSeconds) {
		return "%s 보고 끊김: %d초 넘게 보고 없음".formatted(nodeName, offlineSeconds);
	}

	public static String nodeOnline(String nodeName) {
		return "%s 보고 재개".formatted(nodeName);
	}

	/** 신청을 거절하면 계정이 삭제되므로, 누구의 신청이었는지를 문장에 남겨 둔다 */
	public static String signupRequested(String studentNo, String name) {
		return "가입 신청: %s %s".formatted(studentNo, name);
	}
}
