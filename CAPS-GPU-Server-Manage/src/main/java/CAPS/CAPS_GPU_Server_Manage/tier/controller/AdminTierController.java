package CAPS.CAPS_GPU_Server_Manage.tier.controller;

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
import CAPS.CAPS_GPU_Server_Manage.tier.dto.AdminTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.CreateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.UpdateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.service.TierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 VRAM 선택지 API. 경로의 tiers는 이전 이름에서 왔다 */
@Tag(name = ApiTags.ADMIN_TIER)
@RestController
@RequestMapping("/api/v1/admin/tiers")
@RequiredArgsConstructor
public class AdminTierController {

	private final TierService tierService;

	@Operation(operationId = "adminListTiers", summary = "VRAM 선택지 목록", description = """
			티어 순위, VRAM, 카드 수 순서. 꺼진 선택지와 이전 크기(티어 없음)도 포함한다.""")
	@GetMapping
	public List<AdminTierResponse> list() {
		return tierService.listAll();
	}

	@Operation(operationId = "adminCreateTier", summary = "VRAM 선택지 추가", description = """
			이름과 요율은 티어에서 정한다. 같은 선택지가 있으면 `409 TIER_NAME_DUPLICATED`.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.TIER_NAME_DUPLICATED })
	@ApiResponse(responseCode = "201", description = "추가됨")
	@PostMapping
	public ResponseEntity<AdminTierResponse> create(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody CreateTierRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(tierService.create(admin.userId(), request));
	}

	@Operation(operationId = "adminUpdateTier", summary = "VRAM 선택지 수정", description = """
			본문에 넣은 필드만 바꾼다. 이미 만든 인스턴스의 값은 바뀌지 않는다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.VALIDATION_FAILED })
	@PatchMapping("/{tierId}")
	public AdminTierResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long tierId,
			@Valid @RequestBody UpdateTierRequest request) {
		return tierService.update(admin.userId(), tierId, request);
	}

	@Operation(operationId = "adminDeleteTier", summary = "VRAM 선택지 삭제", description = """
			인스턴스가 쓴 적이 없는 선택지만 지울 수 있다. 쓴 적이 있으면 `409 TIER_IN_USE`(끄면 새로 만들 수 없게 된다).""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.TIER_IN_USE })
	@DeleteMapping("/{tierId}")
	public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser admin, @PathVariable Long tierId) {
		tierService.delete(admin.userId(), tierId);
		return ResponseEntity.noContent().build();
	}
}
