package CAPS.CAPS_GPU_Server_Manage.global.config;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.security.AuthUser;
import lombok.RequiredArgsConstructor;

/** 화면용 설정값 API. 엔티티 없이 설정값만 읽는다. */
@RestController
@RequestMapping("/api/v1/config")
@RequiredArgsConstructor
public class ClientConfigController {

	private final AppProperties properties;

	/** 접속 주소와 접속 명령 템플릿, 요청한 사용자의 역할에 따른 동시 인스턴스 상한 */
	@GetMapping
	public ClientConfigResponse config(@AuthenticationPrincipal AuthUser me) {
		return new ClientConfigResponse(properties.access().host(), properties.access().sshCommandTemplate(),
				properties.instance().maxActive().forRole(me.role()), properties.push().publicKey());
	}
}
