package CAPS.CAPS_GPU_Server_Manage.node.domain;

import java.util.EnumSet;
import java.util.Set;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 장비의 상태. DISCOVERED → PENDING → READY → ACTIVE ⇄ DRAINING이 기본 흐름이다.
 * 사용자에게 자리가 표시되고 인스턴스가 배치되는 상태는 ACTIVE뿐이다.
 * 관리자가 장비에 하는 작업을 어느 상태에서 할 수 있는지는 Action에 모아 둔다. 카드의 자리 수정(측정 중에는 불가)만 NodeService.requireCardEditable이 따로 확인하고, 삭제는 상태를 따지지 않는다.
 */
@Schema(enumAsRef = true, description = """
		장비의 상태. 사용자에게 자리가 표시되고 인스턴스가 배치되는 상태는 `ACTIVE`뿐이다.

		- `DISCOVERED`: 등록 대기. 서버가 연결됐고 관리자의 등록을 기다린다
		- `PENDING`: 측정 중. 등록했거나 재측정을 요청했다
		- `READY`: 운영 전. 측정이 끝났고 카드를 나눌 수 있다
		- `ACTIVE`: 운영 중
		- `DRAINING`: 비우는 중. 새 인스턴스를 배치하지 않는다
		- `CALIBRATION_FAILED`: 측정 실패""")
public enum NodeStatus {

	/** 등록 대기. 서버가 연결됐고 관리자의 등록을 기다린다 */
	DISCOVERED,
	/** 측정 중. 등록했거나 다시 측정을 요청했다 */
	PENDING,
	/** 운영 전. 측정이 끝났고 카드를 나누는 단계다 */
	READY,
	/** 운영 중. 사용자에게 자리가 열린다(장비가 온라인일 때) */
	ACTIVE,
	/** 비우는 중. 이 장비에는 새 인스턴스가 배치되지 않는다 */
	DRAINING,
	/** 측정 실패 */
	CALIBRATION_FAILED;

	/** 관리자가 장비에 하는 작업. 작업마다 허용되는 상태와 작업 후의 상태를 정해 둔다. */
	public enum Action {

		REGISTER(PENDING, "등록 대기 장비만 등록할 수 있습니다.", DISCOVERED),
		/** 이름, 소유 연구실, 동시 인스턴스 상한을 수정한다. 상태는 그대로다 */
		UPDATE(null, "등록 대기 장비는 수정할 수 없습니다. 먼저 등록해 주세요.", PENDING, READY, ACTIVE, DRAINING,
				CALIBRATION_FAILED),
		CALIBRATE(PENDING, "등록 대기이거나 측정 중인 장비는 다시 측정할 수 없습니다.", READY, ACTIVE, DRAINING,
				CALIBRATION_FAILED),
		OPEN(ACTIVE, "운영 전인 장비만 운영을 시작할 수 있습니다.", READY),
		DRAIN(DRAINING, "운영 중인 장비만 비울 수 있습니다.", ACTIVE),
		RESUME(ACTIVE, "비우는 중인 장비만 비우기를 해제할 수 있습니다.", DRAINING);

		/** 작업 후의 상태. null이면 바뀌지 않는다 */
		private final NodeStatus next;
		private final String refusal;
		private final Set<NodeStatus> allowed;

		Action(NodeStatus next, String refusal, NodeStatus first, NodeStatus... rest) {
			this.next = next;
			this.refusal = refusal;
			this.allowed = EnumSet.of(first, rest);
		}
	}

	/** 현재 상태에서 이 작업을 한 뒤의 상태. 허용되지 않는 조합이면 409 INVALID_NODE_STATE 예외를 던진다. */
	public NodeStatus after(Action action) {
		if (!action.allowed.contains(this)) {
			throw new ApiException(ErrorCode.INVALID_NODE_STATE, action.refusal);
		}
		return action.next == null ? this : action.next;
	}
}
