package CAPS.CAPS_GPU_Server_Manage.tier.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.tier.dto.GpuCard;
import CAPS.CAPS_GPU_Server_Manage.tier.service.CardViewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 관리자의 그래픽카드 API. 카드를 쓰고 있는 양과 놓을 수 있는 선택지를 다루므로 tier 패키지에 둔다(카드 자체는 node 패키지에 있다). */
@Tag(name = ApiTags.ADMIN_GPU)
@RestController
@RequestMapping("/api/v1/admin/gpus")
@RequiredArgsConstructor
public class AdminGpuController {

	private final CardViewService cardViewService;

	@Operation(operationId = "adminListGpus", summary = "그래픽카드 목록 조회", description = """
			카드마다 쓰고 있는 인스턴스, 남은 양, 이 카드의 티어의 선택지마다 더 놓을 수 있는 수를 포함한다. 장비 이름순, 카드 번호순.""")
	@GetMapping
	public List<GpuCard> list(
			@Parameter(description = "지정하면 이 장비의 카드만 반환한다") @RequestParam(required = false) Long nodeId) {
		return cardViewService.list(nodeId);
	}
}
