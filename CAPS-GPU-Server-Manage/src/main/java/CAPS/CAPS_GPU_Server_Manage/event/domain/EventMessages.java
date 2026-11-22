package CAPS.CAPS_GPU_Server_Manage.event.domain;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;

/**
 * 이벤트의 문구. 화면에 그대로 보이는 문장은 여기 한 곳에만 둔다.
 * 사용자에게 가는 문장은 종료 사유마다 정해 둔 것이고, Runner가 보낸 글을 넣지 않는다(재시도 횟수 같은 내부 사정이 화면에 나오지 않게 한다).
 * Runner의 글은 이벤트의 payload와 인스턴스의 end_message에 남아 관리자가 본다.
 * 관리자 피드에만 가는 문장은 "대상 무슨 일: 덧붙일 것"의 모양으로 적는다.
 */
public final class EventMessages {

	private EventMessages() {
	}

	/** 인스턴스가 끝난 일(거절, 시작 실패, 비정상 종료, 상실)을 소유자에게 알리는 문장. 종류와 종료 사유로 정해진다. */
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

	/** 실행 중에 비정상 종료된 까닭. 바깥에서 종료시킨 것(KILLED)은 까닭을 알 수 없어 종료된 사실만 적는다 */
	private static String terminated(EndReason endReason) {
		if (endReason == EndReason.HOST_OOM) {
			return "메모리(RAM)를 너무 많이 사용해 인스턴스가 종료되었습니다.";
		}
		if (endReason == EndReason.VRAM_OVERUSE) {
			return "GPU 메모리 사용량이 배정된 크기를 초과해 인스턴스가 종료되었습니다.";
		}
		return "인스턴스가 종료되었습니다.";
	}

	/** 강제 종료. 관리자가 적은 사유는 소유자에게 보이는 글이라 문장에 넣는다 */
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

	/** 신청을 거절하면 계정이 지워지므로, 누구의 신청이었는지를 문장에 적어 둔다 */
	public static String signupRequested(String studentNo, String name) {
		return "가입 신청: %s %s".formatted(studentNo, name);
	}
}
