package CAPS.CAPS_GPU_Server_Manage.tier.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.AdminTierResponse;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.CreateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.UpdateTierRequest;
import CAPS.CAPS_GPU_Server_Manage.tier.service.TierService;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 관리자의 티어 관리 API */
@RestController
@RequestMapping("/api/v1/admin/tiers")
@RequiredArgsConstructor
public class AdminTierController {

	private final TierService tierService;

	/** 티어 목록. 꺼진 티어도 온다. gpuId를 주면 티어마다 그 카드에서의 필요량과 들어가는 수(match)가 함께 온다. */
	@GetMapping
	public List<AdminTierResponse> list(@RequestParam(required = false) Long gpuId) {
		return tierService.listAll(gpuId);
	}

	/** 티어 추가. gpuId를 주면 만들면서 그 카드에 자리를 더한다. */
	@ApiResponse(responseCode = "201", description = "추가됨")
	@PostMapping
	public ResponseEntity<AdminTierResponse> create(@AuthenticationPrincipal AuthUser admin,
			@Valid @RequestBody CreateTierRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED).body(tierService.create(admin.userId(), request));
	}

	/** 티어 수정. 보낸 칸만 바뀐다. */
	@PatchMapping("/{tierId}")
	public AdminTierResponse update(@AuthenticationPrincipal AuthUser admin, @PathVariable Long tierId,
			@Valid @RequestBody UpdateTierRequest request) {
		return tierService.update(admin.userId(), tierId, request);
	}
}
