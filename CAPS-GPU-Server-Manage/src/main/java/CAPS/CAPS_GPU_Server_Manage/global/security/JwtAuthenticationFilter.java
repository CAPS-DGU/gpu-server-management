package CAPS.CAPS_GPU_Server_Manage.global.security;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.security.JwtProvider.AccessTokenClaims;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AuthInfo;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

/**
 * Authorization 헤더의 액세스 토큰으로 사용자를 인증한다.
 * 토큰이 없으면 그대로 통과시키고(보호된 경로면 뒤에서 401), 토큰이 잘못됐으면 여기서 오류를 반환한다.
 */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	private static final String BEARER = "Bearer ";
	private static final String API_PREFIX = "/api/v1/";
	private static final String AUTH_PREFIX = "/api/v1/auth/";
	private static final String ME_PATH = "/api/v1/users/me";
	private static final String PASSWORD_PATH = "/api/v1/users/me/password";

	private final JwtProvider jwtProvider;
	private final UserService userService;
	private final HandlerExceptionResolver exceptionResolver;

	/** 인증 API는 만료된 액세스 토큰이 함께 들어와도 거절하지 않도록 건너뛴다. */
	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI();
		return !path.startsWith(API_PREFIX) || path.startsWith(AUTH_PREFIX);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header == null || !header.startsWith(BEARER)) {
			chain.doFilter(request, response);
			return;
		}
		try {
			authenticate(request, header.substring(BEARER.length()).trim());
		} catch (ApiException e) {
			SecurityContextHolder.clearContext();
			exceptionResolver.resolveException(request, response, null, e);
			return;
		}
		chain.doFilter(request, response);
	}

	private void authenticate(HttpServletRequest request, String token) {
		AccessTokenClaims claims = jwtProvider.parse(token);
		// 역할과 상태가 바뀌면 바로 반영되도록 요청마다 계정을 다시 조회한다
		AuthInfo user = userService.findAuthInfo(claims.userId())
				.orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
		if (user.status() == UserStatus.PENDING) {
			throw new ApiException(ErrorCode.ACCOUNT_PENDING);
		}
		if (user.status() == UserStatus.DISABLED) {
			throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
		}
		if (user.mustChangePassword() && !allowedBeforePasswordChange(request)) {
			throw new ApiException(ErrorCode.PASSWORD_CHANGE_REQUIRED);
		}
		AuthUser principal = new AuthUser(user.id(), user.studentNo(), user.role(), claims.sessionId());
		UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
	}

	/** 임시 비밀번호 계정이 비밀번호를 변경하기 전에 사용할 수 있는 API는 내 정보 조회와 비밀번호 변경뿐이다. */
	private boolean allowedBeforePasswordChange(HttpServletRequest request) {
		String path = request.getRequestURI();
		String method = request.getMethod();
		return (HttpMethod.GET.matches(method) && ME_PATH.equals(path))
				|| (HttpMethod.PATCH.matches(method) && PASSWORD_PATH.equals(path));
	}
}
