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

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.extern.slf4j.Slf4j;

/**
 * 보안 설정. 세션 없이 토큰으로만 인증한다. 사용자와 관리자는 액세스 토큰(JWT)으로, Runner는 Runner 토큰으로 인증한다.
 * 필터에서 난 인증·권한 오류도 GlobalExceptionHandler를 거쳐 같은 모양으로 나간다.
 */
@Slf4j
@Configuration
@EnableWebSecurity
public class SecurityConfig {

	private static final String RUNNER = "RUNNER";

	/** Runner 토큰의 가장 짧은 길이 */
	private static final int MIN_RUNNER_TOKEN_LENGTH = 32;

	/**
	 * Runner 연동 API(/internal/runner/**)만 맡는 체인. 액세스 토큰이 아니라 Runner 토큰(app.runner.api-token)을 본다.
	 * JWT 필터는 이 체인에 없다. 그래서 사용자의 액세스 토큰으로는 이 경로를 부를 수 없다.
	 */
	@Bean
	@Order(1)
	SecurityFilterChain runnerFilterChain(HttpSecurity http, AppProperties properties,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		String token = properties.runner().apiToken();
		if (token == null) {
			log.warn("Runner 토큰(RUNNER_API_TOKEN)이 없습니다. /internal/runner/** 요청을 모두 거절합니다");
		} else if (token.length() < MIN_RUNNER_TOKEN_LENGTH) {
			// 짧은 토큰으로는 뜨지 않는다. 오류 글에는 값을 적지 않는다(로그에 남는다)
			throw new IllegalStateException("Runner 토큰(RUNNER_API_TOKEN)은 32자 이상이어야 합니다. 더 긴 값을 넣거나 비워 두세요.");
		}
		InternalTokenFilter tokenFilter = new InternalTokenFilter(token, RUNNER, exceptionResolver);

		stateless(http.securityMatcher("/internal/runner/**"), exceptionResolver)
				// 토큰이 맞지 않는 요청은 필터가 이미 401로 답했다
				.authorizeHttpRequests(auth -> auth.anyRequest().hasRole(RUNNER))
				.addFilterBefore(tokenFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/** 그 밖의 모든 경로를 맡는 체인 */
	@Bean
	@Order(2)
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtProvider jwtProvider, UserService userService,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtProvider, userService, exceptionResolver);

		stateless(http, exceptionResolver)
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/api/v1/auth/**").permitAll()
						.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
						.requestMatchers("/api/v1/**").authenticated()
						// Runner 연동 API는 위의 체인이 맡는다. 접근 계층 연동 API는 그 단계에서 전용 토큰 필터와 함께 연다
						.requestMatchers("/internal/**").denyAll()
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						.requestMatchers("/actuator/**").denyAll()
						// 그 밖에는 API 문서(/v3/api-docs, /swagger-ui)만 있다. 없는 경로는 404 오류 응답이 나간다
						.anyRequest().permitAll())
				.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/** 두 체인에 공통인 것: 세션과 로그인 화면을 쓰지 않고, 인증·권한 오류를 오류 응답으로 내보낸다 */
	private static HttpSecurity stateless(HttpSecurity http, HandlerExceptionResolver exceptionResolver)
			throws Exception {
		return http
				// 리프레시 쿠키는 SameSite=Strict이고 나머지는 헤더의 토큰으로 인증하므로 CSRF 토큰을 쓰지 않는다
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

	/** 스프링이 기본 계정과 임시 비밀번호를 만들지 않게 한다. 로그인은 AuthService가 맡는다. */
	@Bean
	UserDetailsService userDetailsService() {
		return username -> {
			throw new UsernameNotFoundException(username);
		};
	}
}
