package CAPS.CAPS_GPU_Server_Manage.node.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeResponse;
import CAPS.CAPS_GPU_Server_Manage.node.dto.RegisterNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.dto.UpdateNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 장비 관리 API. 서버 연결부터 운영 시작까지의 흐름이다(API 명세서 7.2). */
@RestController
@RequestMapping("/api/v1/admin/nodes")
@RequiredArgsConstructor
public class AdminNodeController {

	private final NodeService nodeService;

	/** 장비 목록. 등록 대기 장비가 맨 위, 그다음 보고가 끊긴 장비, 그다음 이름순이다. */
	@GetMapping
	public List<NodeResponse> list() {
		return nodeService.list();
	}

	/** 등록 대기 장비의 등록. 이름과 소유 연구실을 정하면 측정 중(PENDING)이 된다. */
	@PostMapping("/{nodeId}/register")
	public NodeResponse register(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId,
			@Valid @RequestBody RegisterNodeRequest request) {
		return nodeService.register(admin.userId(), nodeId, request);
	}

	/** 이름, 소유 연구실, 동시 인스턴스 상한 수정. 보낸 필드만 바뀐다. */
	@PatchMapping("/{nodeId}")
	public NodeResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId,
			@Valid @RequestBody UpdateNodeRequest request) {
		return nodeService.update(admin.userId(), nodeId, request);
	}

	/** 재측정 접수. 실제 측정은 Runner가 한다. */
	@ApiResponse(responseCode = "202", description = "접수됨")
	@PostMapping("/{nodeId}/calibrate")
	public ResponseEntity<NodeResponse> calibrate(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(nodeService.calibrate(admin.userId(), nodeId));
	}

	/** 운영 시작. 이때부터 사용자에게 자리가 표시된다. */
	@PostMapping("/{nodeId}/open")
	public NodeResponse open(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.open(admin.userId(), nodeId);
	}

	/** 비우기. 이 장비에는 새 인스턴스가 배치되지 않는다. */
	@PostMapping("/{nodeId}/drain")
	public NodeResponse drain(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.drain(admin.userId(), nodeId);
	}

	/** 비우기 해제 */
	@PostMapping("/{nodeId}/resume")
	public NodeResponse resume(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.resume(admin.userId(), nodeId);
	}

	/** 장비 삭제. 등록 대기 장비는 언제든, 그 밖의 장비는 인스턴스 이력이 없을 때만 삭제할 수 있다. */
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@DeleteMapping("/{nodeId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		nodeService.delete(admin.userId(), nodeId);
		return ResponseEntity.noContent().build();
	}
}
