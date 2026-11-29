package CAPS.CAPS_GPU_Server_Manage.global.openapi;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiErrorResponse;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.security.JwtAuthenticationFilter;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem.HttpMethod;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import lombok.RequiredArgsConstructor;

/**
 * API 문서(OpenAPI) 설정. OpenAPI 명세는 /v3/api-docs, Swagger UI는 /swagger-ui.html에서 제공한다.
 * 배포 환경에서는 application-prod.yaml에서 둘 다 비활성화한다.
 * 저장소의 docs/openapi.yaml은 이 설정으로 만든 명세를 저장한 파일이다(OpenApiDocsTest).
 */
@Configuration
@RequiredArgsConstructor
public class OpenApiConfig {

	private static final String BEARER = "bearer-key";
	private static final String RUNNER = "runner-token";
	private static final String AUTH_PREFIX = "/api/v1/auth/";
	private static final String ADMIN_PREFIX = "/api/v1/admin/";
	private static final String RUNNER_PREFIX = "/internal/runner/";
	private static final String GATEWAY = "gateway-token";
	private static final String GATEWAY_PREFIX = "/internal/gateway/";
	private static final String ERROR_SCHEMA = "ApiErrorResponse";
	/** @ApiErrors의 값을 addErrorResponses()로 넘길 때만 사용한다. 명세에는 포함되지 않는다 */
	private static final String DECLARED_ERRORS = "x-declared-errors";

	private final AppProperties appProperties;

	@Bean
	OpenAPI openApi() {
		Components components = new Components()
				// 액세스 토큰을 Authorization: Bearer 헤더로 보낸다
				.addSecuritySchemes(BEARER,
						new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
								.description("로그인 응답의 accessToken"))
				// Runner 연동 API는 액세스 토큰이 아니라 Runner 토큰을 같은 헤더로 보낸다
				.addSecuritySchemes(RUNNER, new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
						.description("연결 보고는 공용 토큰(RUNNER_API_TOKEN), 나머지는 연결 보고로 받은 장비별 토큰"))
				.addSecuritySchemes(GATEWAY, new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
						.description("SSH 게이트웨이 토큰(GATEWAY_API_TOKEN)"));

		return new OpenAPI()
				.info(new Info().title("GPU 공동 사용 플랫폼 API").version("v1").description(description()))
				// 명세를 어느 주소에서 열든 그 주소의 백엔드를 호출하도록 상대 경로로 지정한다
				.servers(List.of(new Server().url("/")))
				.components(components)
				.addSecurityItem(new SecurityRequirement().addList(BEARER));
	}

	/** 문서 첫머리에 표시할 공통 안내 */
	private String description() {
		return """
				교내 GPU 서버를 여러 사람이 나눠 쓰는 플랫폼의 백엔드 API다.

				## 인증
				- `인증` 그룹을 제외한 `/api/v1/**` API는 로그인(`POST /api/v1/auth/login`) 응답의 `accessToken`을 \
				`Authorization: Bearer <토큰>` 헤더에 넣어 호출한다. Swagger UI에서는 **Authorize**에 토큰만 입력한다.
				- 액세스 토큰은 %d분 뒤에 만료된다(`401 TOKEN_EXPIRED`). 만료되면 `POST /api/v1/auth/refresh`로 다시 발급받는다. \
				재발급에는 로그인할 때 받은 `refresh_token` 쿠키를 사용한다.
				- `관리자:`로 시작하는 그룹(`/api/v1/admin/**`)은 관리자 계정으로만 호출할 수 있다.
				- `Runner 연동` 그룹(`/internal/runner/**`)은 액세스 토큰이 아니라 Runner 토큰으로 인증한다.

				## 공통 형식
				- 오류 응답은 모두 `{"code": "...", "message": "..."}` 형식이다(`ApiErrorResponse`). \
				`message`는 사용자에게 그대로 보여 줄 수 있는 문장이다. \
				요청 본문의 필드 검증에 실패하면 `fieldErrors`(필드 이름과 이유)가 추가된다.
				- API마다 응답 목록에 그 API가 반환할 수 있는 오류 코드를 표시했다. \
				서버 오류(`500 INTERNAL_ERROR`)는 모든 API가 반환할 수 있어 따로 표시하지 않았다.
				- 페이지 단위로 조회하는 목록에서 `page`는 0부터 시작하고, `size`의 기본값은 20, 최댓값은 100이다. \
				범위를 벗어난 값은 가장 가까운 값으로 바꿔 적용한다.
				- 시각은 UTC 기준이며 `2026-11-20T01:23:45Z` 형식이다.
				- 요청 본문은 JSON으로 보내며 1MB까지 허용한다. JSON이 아니면 `415 UNSUPPORTED_MEDIA_TYPE`을 반환한다.
				""".formatted(appProperties.jwt().accessTtl().toMinutes());
	}

	/** 오류 응답의 스키마. code에는 ErrorCode의 값을 모두 나열한다. */
	@SuppressWarnings({ "rawtypes", "unchecked" })
	private Map<String, Schema> errorSchemas() {
		Map<String, Schema> schemas = ModelConverters.getInstance(true).readAll(ApiErrorResponse.class);
		Schema code = (Schema) schemas.get(ERROR_SCHEMA).getProperties().get("code");
		code.setEnum(Arrays.stream(ErrorCode.values()).map(ErrorCode::name).toList());
		return schemas;
	}

	/** @ApiErrors로 지정한 오류 코드를 Operation에 임시로 저장한다. 경로는 addErrorResponses()에서만 알 수 있어, 공통 코드는 거기서 합친다. */
	@Bean
	OperationCustomizer declaredErrors() {
		return (operation, handlerMethod) -> {
			ApiErrors declared = handlerMethod.getMethodAnnotation(ApiErrors.class);
			if (declared != null) {
				operation.addExtension(DECLARED_ERRORS, List.of(declared.value()));
			}
			return operation;
		};
	}

	/**
	 * 경로에 따라 인증 방식과 오류 응답을 지정하고, 경로와 그룹의 순서를 고정한다.
	 * 경로의 구분은 SecurityConfig와 일치해야 한다.
	 */
	@Bean
	OpenApiCustomizer securityAndErrorsByPath() {
		return openApi -> {
			openApi.setTags(ApiTags.ordered());
			if (openApi.getPaths() == null) {
				return;
			}
			// 오류 응답의 스키마는 여기서 추가한다. openApi()에서 추가하면 참조하는 곳이 아직 없어 springdoc이 삭제한다
			Components components = openApi.getComponents();
			errorSchemas().forEach(components::addSchemas);
			// docs/openapi.yaml을 다시 만들어도 순서가 바뀌지 않도록 스키마와 경로를 이름순으로 정렬한다
			components.setSchemas(new TreeMap<>(components.getSchemas()));
			Paths sorted = new Paths();
			new TreeMap<>(openApi.getPaths()).forEach((path, item) -> {
				item.readOperationsMap().forEach((method, operation) -> {
					describePaging(operation);
					applySecurity(path, operation);
					addErrorResponses(path, method, operation);
				});
				sorted.addPathItem(path, item);
			});
			openApi.setPaths(sorted);
		};
	}

	/** 페이지 단위로 조회하는 목록의 공통 파라미터에 설명을 붙인다. */
	private void describePaging(Operation operation) {
		if (operation.getParameters() == null) {
			return;
		}
		operation.getParameters().forEach(parameter -> {
			if ("page".equals(parameter.getName())) {
				parameter.setDescription("페이지 번호. 0부터 시작한다");
			} else if ("size".equals(parameter.getName())) {
				parameter.setDescription("한 페이지의 항목 수. 1~100");
			}
		});
	}

	/** 인증 API는 토큰 없이 호출하므로 문서에서도 토큰 표시를 제거하고, Runner 연동 API에는 Runner 토큰을 지정한다. */
	private void applySecurity(String path, Operation operation) {
		if (path.startsWith(AUTH_PREFIX)) {
			operation.setSecurity(List.of());
		} else if (path.startsWith(RUNNER_PREFIX)) {
			operation.setSecurity(List.of(new SecurityRequirement().addList(RUNNER)));
		} else if (path.startsWith(GATEWAY_PREFIX)) {
			operation.setSecurity(List.of(new SecurityRequirement().addList(GATEWAY)));
		}
	}

	/** 공통 오류 코드와 @ApiErrors로 지정한 코드를 상태 코드별로 묶어 응답 목록에 추가한다. */
	private void addErrorResponses(String path, HttpMethod method, Operation operation) {
		Set<ErrorCode> codes = commonErrors(path, method, operation);
		codes.addAll(takeDeclaredErrors(operation));

		Map<Integer, List<ErrorCode>> byStatus = codes.stream()
				.collect(Collectors.groupingBy(code -> code.getStatus().value(), TreeMap::new, Collectors.toList()));
		byStatus.forEach((status, sameStatus) -> operation.getResponses()
				.addApiResponse(String.valueOf(status), errorResponse(sameStatus)));
	}

	private Set<ErrorCode> commonErrors(String path, HttpMethod method, Operation operation) {
		Set<ErrorCode> codes = EnumSet.noneOf(ErrorCode.class);
		if (hasInput(operation)) {
			codes.add(ErrorCode.VALIDATION_FAILED);
		}
		if (path.startsWith(RUNNER_PREFIX) || path.startsWith(GATEWAY_PREFIX)) {
			codes.add(ErrorCode.TOKEN_INVALID);
		} else if (!path.startsWith(AUTH_PREFIX)) {
			codes.addAll(List.of(ErrorCode.TOKEN_INVALID, ErrorCode.TOKEN_EXPIRED, ErrorCode.ACCOUNT_DISABLED));
			if (!JwtAuthenticationFilter.allowedBeforePasswordChange(method.name(), path)) {
				codes.add(ErrorCode.PASSWORD_CHANGE_REQUIRED);
			}
			if (path.startsWith(ADMIN_PREFIX)) {
				codes.add(ErrorCode.FORBIDDEN);
			}
		}
		return codes;
	}

	/** 본문, 경로 변수, 쿼리 파라미터 중 하나라도 받는 API는 형식이 잘못되면 400을 반환한다. 쿠키는 형식을 검사하지 않는다. */
	private boolean hasInput(Operation operation) {
		if (operation.getRequestBody() != null) {
			return true;
		}
		return operation.getParameters() != null && operation.getParameters().stream()
				.anyMatch(parameter -> "path".equals(parameter.getIn()) || "query".equals(parameter.getIn()));
	}

	@SuppressWarnings("unchecked")
	private List<ErrorCode> takeDeclaredErrors(Operation operation) {
		Map<String, Object> extensions = operation.getExtensions();
		if (extensions == null || !extensions.containsKey(DECLARED_ERRORS)) {
			return List.of();
		}
		List<ErrorCode> declared = (List<ErrorCode>) extensions.remove(DECLARED_ERRORS);
		if (extensions.isEmpty()) {
			operation.setExtensions(null);
		}
		return declared;
	}

	/** 설명에는 오류 코드와 기본 메시지를 표시한다. 상황에 따라 메시지가 달라지는 코드도 있다. */
	private ApiResponse errorResponse(List<ErrorCode> codes) {
		String description = codes.stream()
				.map(code -> "`" + code.name() + "`: " + code.getMessage())
				.collect(Collectors.joining("\n- ", codes.size() > 1 ? "- " : "", ""));
		return new ApiResponse()
				.description(description)
				.content(new Content().addMediaType(org.springframework.http.MediaType.APPLICATION_JSON_VALUE,
						new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA))));
	}
}
