package CAPS.CAPS_GPU_Server_Manage.runner.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.runner.dto.CalibrationReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.ConnectReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.HeartbeatReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.StatusReport;
import CAPS.CAPS_GPU_Server_Manage.runner.service.RunnerReportService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Runner와 GPU 서버가 결과를 보고하는 API(API 명세서 8.3 ~ 8.6). Runner 토큰으로 호출한다. */
@RestController
@RequestMapping("/internal/runner")
@RequiredArgsConstructor
public class RunnerReportController {

	private final RunnerReportService runnerReportService;

	/** 인스턴스의 상태 보고. 상태가 바뀔 때마다 Runner가 한 번 보낸다. */
	@PostMapping("/instances/{instanceId}/status")
	public StatusReply reportStatus(@PathVariable Long instanceId, @Valid @RequestBody StatusReport report) {
		return runnerReportService.reportStatus(instanceId, report);
	}

	/** 장비의 하트비트 보고 */
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@PostMapping("/heartbeat")
	public ResponseEntity<Void> heartbeat(@Valid @RequestBody HeartbeatReport report) {
		runnerReportService.heartbeat(report);
		return ResponseEntity.noContent().build();
	}

	/** 장비의 측정 결과 보고 */
	@PostMapping("/nodes/{nodeId}/calibration")
	public NodeReply reportCalibration(@PathVariable Long nodeId, @Valid @RequestBody CalibrationReport report) {
		return runnerReportService.reportCalibration(nodeId, report);
	}

	/** GPU 서버의 연결 보고. 처음 연결한 서버는 등록 대기 장비가 된다. */
	@PostMapping("/nodes/connect")
	public NodeReply connect(@Valid @RequestBody ConnectReport report) {
		return runnerReportService.connect(report);
	}
}
