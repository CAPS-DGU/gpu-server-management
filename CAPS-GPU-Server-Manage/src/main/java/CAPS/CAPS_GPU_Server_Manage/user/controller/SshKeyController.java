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

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AddSshKeyRequest;
import CAPS.CAPS_GPU_Server_Manage.user.dto.SshKeyResponse;
import CAPS.CAPS_GPU_Server_Manage.user.service.SshKeyService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 내 SSH 키 API */
@RestController
@RequestMapping("/api/v1/users/me/ssh-keys")
@RequiredArgsConstructor
public class SshKeyController {

	private final SshKeyService sshKeyService;

	/** 내 SSH 키 목록. 등록한 순서대로 반환한다. */
	@GetMapping
	public List<SshKeyResponse> list(@AuthenticationPrincipal AuthUser me) {
		return sshKeyService.list(me.userId());
	}

	/** SSH 키 등록 */
	@ApiResponse(responseCode = "201", description = "등록됨")
	@PostMapping
	public ResponseEntity<SshKeyResponse> register(@AuthenticationPrincipal AuthUser me,
			@Valid @RequestBody AddSshKeyRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(sshKeyService.register(me.userId(), request));
	}

	/** SSH 키 삭제 */
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@DeleteMapping("/{keyId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser me, @PathVariable Long keyId) {
		sshKeyService.delete(me.userId(), keyId);
		return ResponseEntity.noContent().build();
	}
}
