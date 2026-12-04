package CAPS.CAPS_GPU_Server_Manage.setting.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.setting.dto.AdminSettings;
import CAPS.CAPS_GPU_Server_Manage.setting.service.SettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자 설정 */
@Tag(name = ApiTags.ADMIN_TIER)
@RestController
@RequestMapping("/api/v1/admin/settings")
@RequiredArgsConstructor
public class AdminSettingController {

	private final SettingService settingService;

	@Operation(operationId = "adminGetSettings", summary = "설정 조회", description = "실행 시간 제한으로 중지되기 전의 알림 시간.")
	@GetMapping
	public AdminSettings get() {
		return settingService.get();
	}

	@Operation(operationId = "adminPutSettings", summary = "설정 바꾸기", description = "실행 중인 인스턴스에도 다음 확인(1분 안)부터 적용된다.")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PutMapping
	public AdminSettings put(@AuthenticationPrincipal AuthUser admin, @Valid @RequestBody AdminSettings settings) {
		return settingService.put(admin.userId(), settings);
	}
}
