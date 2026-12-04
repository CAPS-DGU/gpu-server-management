package CAPS.CAPS_GPU_Server_Manage.user.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AddSshKeyRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.SshKeyPolicy;
import CAPS.CAPS_GPU_Server_Manage.user.dto.SshKeyResponse;
import CAPS.CAPS_GPU_Server_Manage.user.service.SshKeyPolicyService;
import CAPS.CAPS_GPU_Server_Manage.user.service.SshKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 SSH 키 API */
@Tag(name = ApiTags.SSH_KEY)
@RestController
@RequestMapping("/api/v1/users/me/ssh-keys")
@RequiredArgsConstructor
public class SshKeyController {

	private final SshKeyService sshKeyService;
	private final SshKeyPolicyService policyService;

	@Operation(operationId = "listMySshKeys", summary = "내 SSH 키 목록 조회", description = """
			등록한 순서대로 반환한다.""")
	@GetMapping
	public List<SshKeyResponse> list(@AuthenticationPrincipal AuthUser me) {
		return sshKeyService.list(me.userId());
	}

	@Operation(operationId = "getSshKeyPolicy", summary = "SSH 키 사용 기간 조회", description = """
			새로 등록하는 키를 며칠 동안 쓸 수 있는지 알려 준다. 0이면 기간이 없다.""")
	@GetMapping("/policy")
	public SshKeyPolicy policy() {
		return policyService.get();
	}

	@Operation(operationId = "addMySshKey", summary = "SSH 키 등록", description = """
			공개 키(`.pub` 파일의 한 줄)를 등록한다. 계정마다 10개까지 등록할 수 있다.
			등록할 수 있는 종류는 `ssh-ed25519`, `ssh-rsa`(2048비트 이상), `ecdsa-sha2-nistp256`, `ecdsa-sha2-nistp384`, `ecdsa-sha2-nistp521`이다.
			형식이 올바르지 않으면 `400 SSH_KEY_INVALID`를 반환하고 `message`에 이유를 담는다.
			사용 기간이 정해져 있으면 응답의 `expiresAt`까지 쓸 수 있다. 사용 기간이 끝난 키는 다시 등록할 수 없고(`409 SSH_KEY_EXPIRED`),
			기간이 남은 키를 지웠다가 다시 등록하면 원래의 `expiresAt`을 이어받는다.""")
	@ApiErrors({ ErrorCode.SSH_KEY_INVALID, ErrorCode.SSH_KEY_DUPLICATED, ErrorCode.SSH_KEY_EXPIRED,
			ErrorCode.SSH_KEY_LIMIT_EXCEEDED })
	@ApiResponse(responseCode = "201", description = "등록됨")
	@PostMapping
	public ResponseEntity<SshKeyResponse> register(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody AddSshKeyRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(sshKeyService.register(me.userId(), request));
	}

	@Operation(operationId = "deleteMySshKey", summary = "SSH 키 삭제")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@DeleteMapping("/{keyId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser me, @PathVariable Long keyId) {
		sshKeyService.delete(me.userId(), keyId);
		return ResponseEntity.noContent().build();
	}
}
