package CAPS.CAPS_GPU_Server_Manage.global.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;

/**
 * 보안 설정. 세션 없이 액세스 토큰으로만 인증한다.
 * 필터에서 난 인증·권한 오류도 GlobalExceptionHandler를 거쳐 같은 모양으로 나간다.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtProvider jwtProvider, UserService userService,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
		JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtProvider, userService, exceptionResolver);

		http
				// 리프레시 쿠키는 SameSite=Strict이고 나머지는 헤더의 토큰으로 인증하므로 CSRF 토큰을 쓰지 않는다
				.csrf(AbstractHttpConfigurer::disable)
				.formLogin(AbstractHttpConfigurer::disable)
				.httpBasic(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.requestCache(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/api/v1/auth/**").permitAll()
						.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
						.requestMatchers("/api/v1/**").authenticated()
						// Runner·접근 계층 연동 API는 그 단계에서 전용 토큰 필터와 함께 연다
						.requestMatchers("/internal/**").denyAll()
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						.requestMatchers("/actuator/**").denyAll()
						// 그 밖에는 API 문서(/v3/api-docs, /swagger-ui)만 있다. 없는 경로는 404 오류 응답이 나간다
						.anyRequest().permitAll())
				.exceptionHandling(handling -> handling
						.authenticationEntryPoint((request, response, e) -> exceptionResolver
								.resolveException(request, response, null, new ApiException(ErrorCode.TOKEN_INVALID)))
						.accessDeniedHandler((request, response, e) -> exceptionResolver
								.resolveException(request, response, null, new ApiException(ErrorCode.FORBIDDEN))))
				.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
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
