package CAPS.CAPS_GPU_Server_Manage.runner.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.security.RunnerNode;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.CalibrationReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeUpdateReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeUpdateReply;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeUpdateService;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.ConnectReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.ConnectReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.HeartbeatReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReport;
import CAPS.CAPS_GPU_Server_Manage.runner.service.RunnerReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Runner와 GPU 서버가 결과를 보고하는 API. 연결 보고는 공용 토큰으로, 나머지는 장비별 토큰으로 호출한다. */
@Tag(name = ApiTags.RUNNER)
@RestController
@RequestMapping("/internal/runner")
@RequiredArgsConstructor
public class RunnerReportController {

	private final RunnerReportService runnerReportService;
	private final NodeUpdateService nodeUpdateService;

	@Operation(operationId = "runnerReportInstanceStatus", summary = "인스턴스 상태 보고", description = """
			인스턴스의 상태가 바뀔 때마다 Runner가 한 번 보낸다. 장비별 토큰으로 호출하며, 자기 장비에 배치된 인스턴스만 보고할 수 있다.

			- `PROVISIONING`(선점): 배치되지 않은 접수 상태 인스턴스를 자기 장비의 카드에 배치한다. 다른 카드가 먼저 선점했으면 `409 ALREADY_PLACED`,
			  장비나 카드가 받을 수 없으면 `409 PLACEMENT_REFUSED`다. 응답에 메모리 제한값, 연산 상한, 터널 포트가 있다.
			- 현재 상태와 같은 상태가 다시 오면 바꾸지 않고 `200`을 반환한다. `RUNNING`에 새 `accessInfo`가 오면 접속 정보만 바꾼다.
			- 허용되지 않는 전이에는 `409 INVALID_TRANSITION`을 반환한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.ALREADY_PLACED, ErrorCode.PLACEMENT_REFUSED,
			ErrorCode.INVALID_TRANSITION })
	@PostMapping("/instances/{instanceId}/status")
	public StatusReply reportStatus(@AuthenticationPrincipal RunnerNode runner, @PathVariable Long instanceId,
			@Valid @RequestBody StatusReport report) {
		return runnerReportService.reportStatus(runner, instanceId, report);
	}

	@Operation(operationId = "runnerHeartbeat", summary = "하트비트 보고", description = """
			장비가 정상적으로 응답하는지 알린다. 카드 상태와 인스턴스의 GPU 메모리 사용량을 함께 보낼 수 있다. 자기 장비의 항목만 반영한다.""")
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/heartbeat")
	public ResponseEntity<Void> heartbeat(@AuthenticationPrincipal RunnerNode runner,
			@Valid @RequestBody HeartbeatReport report) {
		runnerReportService.heartbeat(runner, report);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "runnerReportCalibration", summary = "장비 측정 결과 보고", description = """
			측정 중(`PENDING`)인 자기 장비의 측정 결과를 보낸다. 성공하면 장비가 운영 전(`READY`)이 되고, 실패하면 측정 실패(`CALIBRATION_FAILED`)가 된다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE })
	@PostMapping("/nodes/{nodeId}/calibration")
	public NodeReply reportCalibration(@AuthenticationPrincipal RunnerNode runner, @PathVariable Long nodeId,
			@Valid @RequestBody CalibrationReport report) {
		return runnerReportService.reportCalibration(runner, nodeId, report);
	}

	@Operation(operationId = "runnerReportNodeUpdate", summary = "자동 업데이트 보고", description = """
			Runner가 장비를 업데이트하기 전에 `REQUEST`로 묻고, 마친 뒤 `FINISHED`나 `FAILED`를 보낸다.
			`REQUEST`는 그 장비에 활성 인스턴스가 없을 때만 허락하며(`granted`), 허락한 때부터 `FINISHED`가 올 때까지
			그 장비에는 새 인스턴스를 배치하지 않는다. `FAILED` 뒤에는 관리자가 해제할 때까지 배치하지 않는다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PostMapping("/nodes/{nodeId}/update")
	public NodeUpdateReply reportUpdate(@AuthenticationPrincipal RunnerNode runner, @PathVariable Long nodeId,
			@Valid @RequestBody NodeUpdateReport report) {
		return nodeUpdateService.report(runner.nodeId(), nodeId, report);
	}

	@Operation(operationId = "runnerHomeDeleted", summary = "홈 삭제 보고", description = """
			동기화의 `homesToDelete`에 있던 홈 이미지를 NAS에서 지웠다고 알린다.""")
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/homes/{name}/deleted")
	public ResponseEntity<Void> homeDeleted(@AuthenticationPrincipal RunnerNode runner, @PathVariable String name) {
		runnerReportService.homeDeleted(runner, name);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "runnerConnectNode", summary = "GPU 서버 연결 보고", description = """
			공용 토큰(설치할 때 넣는 등록용 토큰)으로 호출한다. 처음 연결한 서버는 등록 대기 장비로 장비 목록에 나타난다.
			장비에 토큰이 없으면 장비별 토큰(`nodeToken`)을 발급해 한 번만 응답에 담는다. Runner는 그 토큰으로 나머지 API를 호출한다.""")
	@PostMapping("/nodes/connect")
	public ConnectReply connect(@Valid @RequestBody ConnectReport report) {
		return runnerReportService.connect(report);
	}
}
