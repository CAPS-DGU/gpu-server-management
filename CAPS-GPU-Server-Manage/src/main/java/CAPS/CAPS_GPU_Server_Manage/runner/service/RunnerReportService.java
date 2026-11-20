package CAPS.CAPS_GPU_Server_Manage.runner.service;

import org.springframework.stereotype.Service;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.CalibrationReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.ConnectReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.HeartbeatReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReport;

/**
 * Runner와 GPU 서버가 올리는 보고(API 명세서 8.3 ~ 8.6): 인스턴스의 상태, 장비의 생존, 측정 결과, 서버의 연결.
 * 지금은 껍데기다. 주소와 인증, 요청과 응답의 모양만 있고 보고를 반영하지 않는다.
 */
@Service
public class RunnerReportService {

	/**
	 * 인스턴스의 상태 보고를 반영한다. 구현할 때 할 일:
	 * - status에 맞는 칸이 왔는지 본다(PROVISIONING이면 nodeId·gpuIndex, RUNNING이면 accessInfo, 끝난 상태면 endReason)
	 * - 상태는 InstanceService.transit을 지나서만 바꾼다. 허용되지 않는 전이는 409 INVALID_TRANSITION이고 지금의 status와 desired를 함께 준다
	 * - 지금 상태와 같은 status가 다시 오면 아무것도 바꾸지 않고 200이다. PROVISIONING이면 처음 정한 computeLimitPct를 다시 준다
	 * - PROVISIONING(배치 보고): 인스턴스 다음에 카드의 순서로 잠근다. 장비가 ACTIVE가 아니거나 그 카드에 그 티어의 빈 자리가 없으면
	 *   409 TIER_NOT_REGISTERED다. 카드와 메모리 설정값(가용 크기 + 그 모델의 손실)을 적고, 연산 제한이 켜진 티어면 연산 상한을 정해 적고 응답에 담는다
	 * - RUNNING: 접속 정보를 적고 시작 시각을 occurredAt으로 적는다(과금 시작)
	 * - REJECTED, FAILED: 끝난 시각과 사유를 적고 이벤트를 남긴다
	 * - STOPPED, LOST: 끝난 시각을 적고 사용분을 정산한다. 비정상 종료(HOST_OOM, KILLED, VRAM_OVERUSE)와 상실은 이벤트를 남긴다
	 * - occurredAt이 서버 시각보다 1분 넘게 앞서거나 생성 시각보다 이르면 가까운 쪽으로 맞추고 WARN을 남긴다
	 */
	public StatusReply reportStatus(Long instanceId, StatusReport report) {
		throw new ApiException(ErrorCode.NOT_IMPLEMENTED);
	}

	/**
	 * 장비의 생존 보고를 반영한다. 구현할 때 할 일:
	 * - reachable이 true인 장비의 마지막 보고 시각을 일괄 수정 한 번으로 적는다
	 * - 모르는 장비 id는 건너뛴다
	 */
	public void heartbeat(HeartbeatReport report) {
		throw new ApiException(ErrorCode.NOT_IMPLEMENTED);
	}

	/**
	 * 장비의 측정 결과를 반영한다. 측정 중(PENDING)인 장비에만 받는다. 구현할 때 할 일:
	 * - 카드의 모델을 찾거나 만들고 손실과 여유분을 갱신한다
	 * - 카드를 번호로 찾아 만들거나 풀을 갱신한다. 카드에 정해 둔 자리는 건드리지 않는다
	 * - 장비를 운영 전(READY)으로 바꾸고 측정 시각, CPU·RAM·디스크, 동시 인스턴스 상한(관리자가 고친 값이 없을 때만 권고값)을 채운다
	 * - NODE_CALIBRATED 이벤트에 측정 원본값을 남긴다
	 * - 실패 보고면 장비를 CALIBRATION_FAILED로 바꾸고 NODE_CALIBRATION_FAILED 이벤트에 error를 남긴다
	 */
	public NodeReply reportCalibration(Long nodeId, CalibrationReport report) {
		throw new ApiException(ErrorCode.NOT_IMPLEMENTED);
	}

	/**
	 * 서버의 연결 보고를 반영한다. 같은 보고가 다시 와도 같은 장비로 이어진다. 구현할 때 할 일:
	 * - machineId로 장비를 찾는다. 없으면 등록 대기(DISCOVERED) 장비를 만들고 NODE_CONNECTED 이벤트를 남긴다.
	 *   이름은 hostname이고 같은 이름의 장비가 있으면 뒤에 -2, -3을 붙인다
	 * - 있으면 주소, 드라이버, CPU·RAM·디스크, 카드 요약을 새 값으로 적고 마지막 보고 시각을 지금으로 한다. 상태와 이름, 정해 둔 자리는 그대로 둔다
	 * - 카드는 요약(예: RTX A6000 × 2)만 만들어 둔다. 카드 행은 측정 보고가 만든다
	 * - 동시에 온 같은 보고는 machine_id의 유일 제약에 걸린 쪽이 다시 읽어 잇는다
	 */
	public NodeReply connect(ConnectReport report) {
		throw new ApiException(ErrorCode.NOT_IMPLEMENTED);
	}
}
