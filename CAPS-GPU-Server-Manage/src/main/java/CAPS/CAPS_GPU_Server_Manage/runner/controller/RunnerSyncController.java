package CAPS.CAPS_GPU_Server_Manage.runner.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncResponse;
import CAPS.CAPS_GPU_Server_Manage.runner.service.RunnerSyncService;
import lombok.RequiredArgsConstructor;

/** Runner가 기대 상태를 가져가는 API(API 명세서 8.2). Runner 토큰으로 호출한다. */
@RestController
@RequestMapping("/internal/runner")
@RequiredArgsConstructor
public class RunnerSyncController {

	private final RunnerSyncService runnerSyncService;

	/** 장비 목록과 활성 인스턴스의 기대 상태. Runner가 실제 상태와 비교해 다른 부분을 맞춘다. */
	@GetMapping("/sync")
	public SyncResponse sync() {
		return runnerSyncService.sync();
	}
}
