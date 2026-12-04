package CAPS.CAPS_GPU_Server_Manage.user.controller;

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
import CAPS.CAPS_GPU_Server_Manage.user.dto.SshKeyPolicy;
import CAPS.CAPS_GPU_Server_Manage.user.service.SshKeyPolicyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = ApiTags.ADMIN_USER)
@RestController
@RequestMapping("/api/v1/admin/settings/ssh-keys")
@RequiredArgsConstructor
public class AdminSshKeyPolicyController {

	private final SshKeyPolicyService policyService;

	@Operation(operationId = "adminGetSshKeyPolicy", summary = "SSH 키 사용 기간 조회")
	@GetMapping
	public SshKeyPolicy get() {
		return policyService.get();
	}

	@Operation(operationId = "adminPutSshKeyPolicy", summary = "SSH 키 사용 기간 변경", description = """
			이미 등록된 키의 기간은 늘어나지 않는다. 기간이 없던 키는 지금부터 새 기간을 받고, 새 기간보다 늦게 끝나는 키는
			새 기간에 맞춘다. 0이면 모든 키의 기간을 없앤다.""")
	@ApiErrors({ ErrorCode.VALIDATION_FAILED })
	@PutMapping
	public SshKeyPolicy put(@AuthenticationPrincipal AuthUser admin, @Valid @RequestBody SshKeyPolicy policy) {
		return policyService.put(admin.userId(), policy);
	}
}
