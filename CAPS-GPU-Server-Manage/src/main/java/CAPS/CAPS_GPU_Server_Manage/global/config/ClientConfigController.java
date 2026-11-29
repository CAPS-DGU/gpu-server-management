package CAPS.CAPS_GPU_Server_Manage.global.config;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/** 화면용 설정값 API. 엔티티 없이 설정값만 읽는다. */
@Tag(name = ApiTags.CONFIG)
@RestController
@RequestMapping("/api/v1/config")
@RequiredArgsConstructor
public class ClientConfigController {

	private final AppProperties properties;

	@Operation(operationId = "getClientConfig", summary = "화면 설정값 조회", description = """
			접속 주소, 접속 명령 템플릿, 요청한 사용자의 역할에 적용되는 동시 인스턴스 상한을 반환한다.""")
	@GetMapping
	public ClientConfigResponse config(@AuthenticationPrincipal AuthUser me) {
		return new ClientConfigResponse(properties.access().host(), properties.access().sshCommandTemplate(),
				properties.instance().maxActive().forRole(me.role()), properties.push().publicKey(),
				properties.access().supportContact(), properties.notebook().enabled());
	}
}
