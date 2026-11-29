package CAPS.CAPS_GPU_Server_Manage.runner.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.CalibrationReport;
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

/** Runner와 GPU 서버가 결과를 보고하는 API. Runner 토큰으로 호출한다. */
@Tag(name = ApiTags.RUNNER)
@RestController
@RequestMapping("/internal/runner")
@RequiredArgsConstructor
public class RunnerReportController {

	private final RunnerReportService runnerReportService;

	@Operation(operationId = "runnerReportInstanceStatus", summary = "인스턴스 상태 보고", description = """
			인스턴스의 상태가 바뀔 때마다 Runner가 한 번 보낸다.
			아직 구현하지 않아 지금은 본문 형식만 검사하고 `501`을 반환한다.""")
	@PostMapping("/instances/{instanceId}/status")
	public StatusReply reportStatus(@PathVariable Long instanceId, @Valid @RequestBody StatusReport report) {
		return runnerReportService.reportStatus(instanceId, report);
	}

	@Operation(operationId = "runnerHeartbeat", summary = "하트비트 보고", description = """
			장비가 정상적으로 응답하는지 알린다.
			아직 구현하지 않아 지금은 본문 형식만 검사하고 `501`을 반환한다.""")
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/heartbeat")
	public ResponseEntity<Void> heartbeat(@Valid @RequestBody HeartbeatReport report) {
		runnerReportService.heartbeat(report);
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "runnerReportCalibration", summary = "장비 측정 결과 보고", description = """
			아직 구현하지 않아 지금은 본문 형식만 검사하고 `501`을 반환한다.""")
	@PostMapping("/nodes/{nodeId}/calibration")
	public NodeReply reportCalibration(@PathVariable Long nodeId, @Valid @RequestBody CalibrationReport report) {
		return runnerReportService.reportCalibration(nodeId, report);
	}

	@Operation(operationId = "runnerConnectNode", summary = "GPU 서버 연결 보고", description = """
			처음 연결한 서버는 등록 대기 장비로 장비 목록에 나타난다.
			아직 구현하지 않아 지금은 본문 형식만 검사하고 `501`을 반환한다.""")
	@PostMapping("/nodes/connect")
	public NodeReply connect(@Valid @RequestBody ConnectReport report) {
		return runnerReportService.connect(report);
	}
}
