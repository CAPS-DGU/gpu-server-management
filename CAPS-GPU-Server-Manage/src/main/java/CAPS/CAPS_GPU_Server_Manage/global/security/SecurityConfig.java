package CAPS.CAPS_GPU_Server_Manage.global.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import CAPS.CAPS_GPU_Server_Manage.auth.service.LoginSessionService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.extern.slf4j.Slf4j;

/**
 * 보안 설정. HTTP 세션을 만들지 않고 요청마다 토큰으로 인증한다. 사용자와 관리자는 액세스 토큰(JWT)으로,
 * Runner는 연결 보고만 공용 토큰으로, 나머지는 장비별 토큰으로 인증한다.
 * 필터에서 발생한 인증 오류와 권한 오류도 GlobalExceptionHandler를 거쳐 같은 형식으로 응답한다.
 */
@Slf4j
@Configuration
@EnableWebSecurity
public class SecurityConfig {

	private static final String RUNNER = "RUNNER";
	private static final String GATEWAY = "GATEWAY";

	/** 연결 보고. 이 경로만 공용 토큰으로 호출한다 */
	private static final String CONNECT_PATH = "/internal/runner/nodes/connect";

	/** Runner 토큰의 최소 길이 */
	private static final int MIN_RUNNER_TOKEN_LENGTH = 32;

	/**
	 * 서버의 연결 보고(/internal/runner/nodes/connect) 전용 체인. 공용 토큰(app.runner.api-token)을 검증한다.
	 * 공용 토큰은 GPU 서버에 runner를 설치할 때 넣는 등록용 토큰이고, 이 경로에만 쓸 수 있다.
	 * 연결 보고의 응답으로 받은 장비별 토큰으로 나머지 Runner 연동 API를 호출한다(runnerFilterChain).
	 */
	@Bean
	@Order(0)
	SecurityFilterChain runnerConnectFilterChain(HttpSecurity http, AppProperties properties,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		String token = properties.runner().apiToken();
		if (token == null) {
			log.warn("Runner 토큰(RUNNER_API_TOKEN)이 없습니다. GPU 서버의 연결 보고를 모두 거절합니다");
		} else if (token.length() < MIN_RUNNER_TOKEN_LENGTH) {
			// 토큰이 짧으면 애플리케이션이 시작되지 않는다. 오류 메시지는 로그에 남으므로 값을 넣지 않는다
			throw new IllegalStateException("Runner 토큰(RUNNER_API_TOKEN)은 32자 이상이어야 합니다. 더 긴 값을 넣거나 비워 두세요.");
		}
		InternalTokenFilter tokenFilter = new InternalTokenFilter(token, RUNNER, exceptionResolver);

		stateless(http.securityMatcher(CONNECT_PATH), exceptionResolver)
				// 토큰이 일치하지 않는 요청은 필터가 이미 401을 반환했다
				.authorizeHttpRequests(auth -> auth.anyRequest().hasRole(RUNNER))
				.addFilterBefore(tokenFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/**
	 * Runner 연동 API(/internal/runner/**)에서 연결 보고를 뺀 나머지의 체인. 장비별 토큰을 검증한다.
	 * 장비별 토큰으로는 자기 장비와 자기 장비에 배치된 인스턴스만 보고할 수 있다(RunnerReportService, RunnerSyncService가 확인한다).
	 * JWT 필터는 이 체인에 없다. 그래서 사용자의 액세스 토큰으로는 이 경로를 호출할 수 없다.
	 */
	@Bean
	@Order(1)
	SecurityFilterChain runnerFilterChain(HttpSecurity http, NodeRepository nodeRepository,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		NodeTokenFilter tokenFilter = new NodeTokenFilter(nodeRepository::findIdByTokenHash, exceptionResolver);

		stateless(http.securityMatcher("/internal/runner/**"), exceptionResolver)
				.authorizeHttpRequests(auth -> auth.anyRequest().hasRole(RUNNER))
				.addFilterBefore(tokenFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/**
	 * SSH 게이트웨이의 접속 경로 조회(/internal/gateway/**) 체인. 게이트웨이 토큰(app.gateway.api-token)을 검증한다.
	 * 토큰을 설정하지 않은 백엔드는 이 경로를 모두 거절한다. Runner 토큰과 사용자 액세스 토큰으로는 호출할 수 없다.
	 */
	@Bean
	@Order(2)
	SecurityFilterChain gatewayFilterChain(HttpSecurity http, AppProperties properties,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		String token = properties.gateway().apiToken();
		if (token != null && token.length() < MIN_RUNNER_TOKEN_LENGTH) {
			throw new IllegalStateException("게이트웨이 토큰(GATEWAY_API_TOKEN)은 32자 이상이어야 합니다. 더 긴 값을 넣거나 비워 두세요.");
		}
		InternalTokenFilter tokenFilter = new InternalTokenFilter(token, GATEWAY, exceptionResolver);
		stateless(http.securityMatcher("/internal/gateway/**"), exceptionResolver)
				.authorizeHttpRequests(auth -> auth.anyRequest().hasRole(GATEWAY))
				.addFilterBefore(tokenFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/** 그 밖의 모든 경로를 처리하는 체인 */
	@Bean
	@Order(3)
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtProvider jwtProvider,
			LoginSessionService loginSessionService, UserService userService, AppProperties properties,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtProvider, loginSessionService, userService,
				exceptionResolver, properties.auth().requireTwoFactorForAdmins());

		stateless(http, exceptionResolver)
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/api/v1/auth/**").permitAll()
						// 서비스 상태와 공지는 로그인 화면에서도 보인다(서버 수와 공지만 담는다)
						.requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/status", "/api/v1/status/history").permitAll()
						.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
						.requestMatchers("/api/v1/**").authenticated()
						// /internal/runner/**는 위의 runnerFilterChain이 처리한다. 그 밖의 /internal/** 경로는 아직 없으므로 모두 거절한다
						.requestMatchers("/internal/**").denyAll()
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						.requestMatchers("/actuator/**").denyAll()
						// 그 밖에는 API 문서(/v3/api-docs, /swagger-ui)만 있다. 없는 경로에는 404 오류 응답을 반환한다
						.anyRequest().permitAll())
				.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/** 두 체인의 공통 설정. HTTP 세션과 스프링 시큐리티의 기본 로그인 화면을 사용하지 않고, 인증 오류와 권한 오류를 오류 응답으로 반환한다 */
	private static HttpSecurity stateless(HttpSecurity http, HandlerExceptionResolver exceptionResolver)
			throws Exception {
		return http
				// 리프레시 쿠키는 SameSite=Strict이고 나머지는 헤더의 토큰으로 인증하므로 CSRF 토큰을 사용하지 않는다
				.csrf(AbstractHttpConfigurer::disable)
				.formLogin(AbstractHttpConfigurer::disable)
				.httpBasic(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.requestCache(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.exceptionHandling(handling -> handling
						.authenticationEntryPoint((request, response, e) -> exceptionResolver
								.resolveException(request, response, null, new ApiException(ErrorCode.TOKEN_INVALID)))
						.accessDeniedHandler((request, response, e) -> exceptionResolver
								.resolveException(request, response, null, new ApiException(ErrorCode.FORBIDDEN))));
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	/** 스프링 시큐리티가 기본 계정(user)과 무작위 비밀번호를 자동으로 만들지 않게 한다. 로그인은 AuthService가 처리한다. */
	@Bean
	UserDetailsService userDetailsService() {
		return username -> {
			throw new UsernameNotFoundException(username);
		};
	}
}
