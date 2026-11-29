package CAPS.CAPS_GPU_Server_Manage.runner.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncResponse;
import CAPS.CAPS_GPU_Server_Manage.runner.service.RunnerSyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** Runner가 기대 상태를 조회하는 API. Runner 토큰으로 호출한다. */
@Tag(name = ApiTags.RUNNER)
@RestController
@RequestMapping("/internal/runner")
@RequiredArgsConstructor
public class RunnerSyncController {

	private final RunnerSyncService runnerSyncService;

	@Operation(operationId = "runnerSync", summary = "기대 상태 조회", description = """
			장비와 카드의 자리, 활성 인스턴스의 기대 상태를 반환한다. Runner는 실제 상태와 비교해 다른 부분을 맞춘다.
			아직 구현하지 않아 지금은 `501`을 반환한다.""")
	@GetMapping("/sync")
	public SyncResponse sync() {
		return runnerSyncService.sync();
	}
}
