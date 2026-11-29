package CAPS.CAPS_GPU_Server_Manage.notebook.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiErrors;
import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import CAPS.CAPS_GPU_Server_Manage.notebook.dto.NotebookLink;
import CAPS.CAPS_GPU_Server_Manage.notebook.service.NotebookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 내 인스턴스의 JupyterLab 열기 */
@Tag(name = ApiTags.INSTANCE)
@RestController
@RequestMapping("/api/v1/instances")
@RequiredArgsConstructor
public class NotebookController {

	private final NotebookService notebookService;

	@Operation(operationId = "openNotebook", summary = "브라우저에서 JupyterLab 열기", description = """
			일회용 입장권이 붙은 노트북 주소를 반환한다. 화면은 이 주소를 새 탭에서 연다. 입장권은 한 번만, 짧은 시간 안에 쓸 수 있다.
			자기 인스턴스만 열 수 있다(관리자도 다른 사용자의 노트북은 열 수 없다). 다른 사용자의 인스턴스에는 `404`를 반환한다.
			실행 중이 아니거나 노트북이 없는 인스턴스, 노트북 기능을 설정하지 않은 서버에서는 `409 NOTEBOOK_UNAVAILABLE`을 반환한다.
			`target`이 `tensorboard`이면 입장한 뒤 JupyterLab 대신 TensorBoard(`proxy/6006/`)로 간다. TensorBoard는 사용자가 인스턴스에서 먼저 실행해 두어야 한다.""")
	@ApiErrors({ ErrorCode.NOT_FOUND, ErrorCode.NOTEBOOK_UNAVAILABLE })
	@PostMapping("/{instanceId}/notebook")
	public NotebookLink open(@AuthenticationPrincipal AuthUser me, @PathVariable Long instanceId,
			@Parameter(description = "입장한 뒤 갈 곳", schema = @Schema(allowableValues = { "lab", "tensorboard" }, defaultValue = "lab"))
			@RequestParam(required = false) String target) {
		return notebookService.open(me.userId(), instanceId, NotebookService.Target.parse(target));
	}
}
