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

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeResponse;
import CAPS.CAPS_GPU_Server_Manage.node.dto.RegisterNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.dto.UpdateNodeRequest;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 관리자의 장비 관리 API. 장비는 연결(등록 대기) → 등록 → 측정 → 카드 나누기 → 운영 시작의 순서로 사용자에게 공개된다.
 * 연결과 측정 결과는 GPU 서버와 Runner가 보고한다(runner 패키지).
 */
@Tag(name = ApiTags.ADMIN_NODE)
@RestController
@RequestMapping("/api/v1/admin/nodes")
@RequiredArgsConstructor
public class AdminNodeController {

	private final NodeService nodeService;

	@Operation(operationId = "adminListNodes", summary = "장비 목록 조회", description = """
			등록 대기 장비가 맨 위에, 그다음에 보고가 끊긴 장비가 나오고, 나머지는 이름순이다.
			카드별 자리와 연산 상한, 장비의 티어별 자리를 포함한다.""")
	@GetMapping
	public List<NodeResponse> list() {
		return nodeService.list();
	}

	@Operation(operationId = "adminRegisterNode", summary = "등록 대기 장비 등록", description = """
			이름과 소유 연구실을 지정한다. 등록하면 측정 중(`PENDING`) 상태가 된다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE, ErrorCode.NODE_NAME_DUPLICATED })
	@PostMapping("/{nodeId}/register")
	public NodeResponse register(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId,
			@Valid @RequestBody RegisterNodeRequest request) {
		return nodeService.register(admin.userId(), nodeId, request);
	}

	@Operation(operationId = "adminUpdateNode", summary = "장비 수정", description = """
			이름, 소유 연구실, 동시 인스턴스 상한 중 본문에 넣은 필드만 변경한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE, ErrorCode.NODE_NAME_DUPLICATED })
	@PatchMapping("/{nodeId}")
	public NodeResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId,
			@Valid @RequestBody UpdateNodeRequest request) {
		return nodeService.update(admin.userId(), nodeId, request);
	}

	@Operation(operationId = "adminCalibrateNode", summary = "재측정 요청", description = """
			장비를 측정 중(`PENDING`) 상태로 바꾼다. 측정은 Runner가 수행한다.
			활성 인스턴스가 있는 장비는 재측정할 수 없다(`409 NODE_NOT_EMPTY`).""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE, ErrorCode.NODE_NOT_EMPTY })
	@ApiResponse(responseCode = "202", description = "접수됨")
	@PostMapping("/{nodeId}/calibrate")
	public ResponseEntity<NodeResponse> calibrate(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return ResponseEntity.status(HttpStatus.ACCEPTED).body(nodeService.calibrate(admin.userId(), nodeId));
	}

	@Operation(operationId = "adminOpenNode", summary = "운영 시작", description = """
			운영 전(`READY`) 장비를 정상(`ACTIVE`) 상태로 바꾼다. 이때부터 사용자에게 자리가 표시된다.
			자리를 지정한 카드가 있어야 하고, 필요량의 합계가 풀을 초과한 카드가 없어야 하며, 장비가 온라인이어야 한다.
			조건을 만족하지 않으면 `409 NODE_NOT_READY`를 반환하고 `message`에 이유를 담는다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE, ErrorCode.NODE_NOT_READY })
	@PostMapping("/{nodeId}/open")
	public NodeResponse open(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.open(admin.userId(), nodeId);
	}

	@Operation(operationId = "adminDrainNode", summary = "비우기", description = """
			이 장비에는 새 인스턴스를 배치하지 않는다. 실행 중인 인스턴스는 그대로 둔다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE })
	@PostMapping("/{nodeId}/drain")
	public NodeResponse drain(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.drain(admin.userId(), nodeId);
	}

	@Operation(operationId = "adminClearNodeUpdateFailure", summary = "자동 업데이트 실패 해제", description = """
			업데이트 뒤의 점검에 실패한 장비(`updateState`가 `FAILED`)를 확인한 뒤 다시 인스턴스를 받게 한다.
			`UPDATING`인 장비는 시작한 지 2시간이 지나도 끝나지 않았을 때만 해제할 수 있다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE })
	@PostMapping("/{nodeId}/update/clear")
	public NodeResponse clearUpdateFailure(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.clearUpdateFailure(admin.userId(), nodeId);
	}

	@Operation(operationId = "adminResumeNode", summary = "비우기 해제")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.INVALID_NODE_STATE })
	@PostMapping("/{nodeId}/resume")
	public NodeResponse resume(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.resume(admin.userId(), nodeId);
	}

	@Operation(operationId = "adminRevokeNodeToken", summary = "장비 토큰 초기화", description = """
			장비별 토큰을 무효로 한다. 이전 토큰으로 오는 Runner의 보고는 `401`이 되고, Runner가 다음 연결 보고에서 새 토큰을 받는다.
			Runner를 다시 설치해 토큰을 잃었거나 토큰이 샜을 때 사용한다. 실행 중인 인스턴스는 그대로다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND })
	@PostMapping("/{nodeId}/token/revoke")
	public NodeResponse revokeToken(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		return nodeService.revokeToken(admin.userId(), nodeId);
	}

	@Operation(operationId = "adminDeleteNode", summary = "장비 삭제", description = """
			등록 대기 장비는 언제든, 그 밖의 장비는 인스턴스 이력이 없을 때만 삭제할 수 있다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.NODE_IN_USE })
	@ApiResponse(responseCode = "204", description = "본문 없음")
	@DeleteMapping("/{nodeId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser admin, @PathVariable Long nodeId) {
		nodeService.delete(admin.userId(), nodeId);
		return ResponseEntity.noContent().build();
	}
}
