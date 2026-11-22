package CAPS.CAPS_GPU_Server_Manage.global.config;

import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

/**
 * API 문서(Swagger) 설정. OpenAPI 명세는 /v3/api-docs, Swagger UI는 /swagger-ui.html에서 제공한다.
 * 배포 환경에서는 application-prod.yaml에서 둘 다 끈다.
 */
@Configuration
public class OpenApiConfig {

	private static final String BEARER = "bearer-key";
	private static final String RUNNER = "runner-token";
	private static final String PUBLIC_PREFIX = "/api/v1/auth/";
	private static final String RUNNER_PREFIX = "/internal/runner/";

	@Bean
	OpenAPI openApi() {
		return new OpenAPI()
				.info(new Info()
						.title("GPU 공동 사용 플랫폼 API")
						.version("v1")
						.description("로그인(/api/v1/auth/login)으로 받은 accessToken을 화면의 Authorize에 입력하면 "
								+ "로그인이 필요한 API를 호출할 수 있다."))
				// 액세스 토큰을 Authorization: Bearer 헤더로 보낸다
				.components(new Components()
						.addSecuritySchemes(BEARER,
								new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))
						// Runner 연동 API는 액세스 토큰이 아니라 Runner 토큰을 같은 헤더로 보낸다
						.addSecuritySchemes(RUNNER, new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
								.description("Runner 토큰(RUNNER_API_TOKEN)")))
				.addSecurityItem(new SecurityRequirement().addList(BEARER));
	}

	/**
	 * 인증 API는 토큰 없이 호출하므로 문서에서도 토큰 표시를 빼고, Runner 연동 API에는 Runner 토큰을 지정한다.
	 * 경로는 SecurityConfig와 일치해야 한다.
	 */
	@Bean
	OpenApiCustomizer securityByPath() {
		return openApi -> {
			if (openApi.getPaths() == null) {
				return;
			}
			openApi.getPaths().forEach((path, item) -> {
				if (path.startsWith(PUBLIC_PREFIX)) {
					item.readOperations().forEach(operation -> operation.setSecurity(List.of()));
				} else if (path.startsWith(RUNNER_PREFIX)) {
					item.readOperations().forEach(
							operation -> operation.setSecurity(List.of(new SecurityRequirement().addList(RUNNER))));
				}
			});
		};
	}
}
