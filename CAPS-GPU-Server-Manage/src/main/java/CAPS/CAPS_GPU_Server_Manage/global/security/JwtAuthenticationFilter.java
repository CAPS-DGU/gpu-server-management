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

import CAPS.CAPS_GPU_Server_Manage.auth.service.LoginSessionService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.security.JwtProvider.AccessTokenClaims;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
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
 * 서명과 만료, 계정 상태, 로그인 세션, 임시 비밀번호 상태를 이 순서로 확인하고 먼저 걸린 오류를 반환한다.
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
	private final LoginSessionService loginSessionService;
	private final UserService userService;
	private final HandlerExceptionResolver exceptionResolver;
	/** 켜면 2단계 로그인을 설정하지 않은 관리자는 설정 전까지 allowedBeforeTwoFactor의 API만 쓸 수 있다 */
	private final boolean requireTwoFactorForAdmins;

	/**
	 * /api/v1/ 밖의 경로와 인증 API(/api/v1/auth/**)에는 이 필터를 적용하지 않는다.
	 * 인증 API는 만료된 액세스 토큰이 함께 들어와도 거절하지 않아야 한다.
	 */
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
		} catch (RuntimeException e) {
			// 인증 오류(ApiException)뿐 아니라 Redis나 DB에 연결하지 못한 경우도 같은 형식의 오류 응답으로 반환한다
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
		if (user.status() == UserStatus.DORMANT) {
			throw new ApiException(ErrorCode.ACCOUNT_DORMANT);
		}
		// 로그인 세션이 삭제됐으면 토큰이 만료 전이어도 거절한다
		if (!loginSessionService.isActive(claims.sessionId(), claims.userId())) {
			throw new ApiException(ErrorCode.TOKEN_INVALID);
		}
		if (user.mustChangePassword()
				&& !allowedBeforePasswordChange(request.getMethod(), request.getRequestURI())) {
			throw new ApiException(ErrorCode.PASSWORD_CHANGE_REQUIRED);
		}
		if (requireTwoFactorForAdmins && user.role() == Role.ADMIN && !user.twoFactorEnabled()
				&& !allowedBeforeTwoFactor(request.getMethod(), request.getRequestURI())) {
			throw new ApiException(ErrorCode.TWO_FACTOR_SETUP_REQUIRED);
		}
		AuthUser principal = new AuthUser(user.id(), user.studentNo(), user.role(), claims.sessionId());
		UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
	}

	/**
	 * 임시 비밀번호 계정이 비밀번호를 변경하기 전에 사용할 수 있는 API는 내 정보 조회와 비밀번호 변경뿐이다.
	 * API 문서(OpenApiConfig)도 이 메서드로 PASSWORD_CHANGE_REQUIRED를 표시할 API를 정한다.
	 */
	public static boolean allowedBeforeTwoFactor(String method, String path) {
		return (HttpMethod.GET.matches(method) && ME_PATH.equals(path)) || path.startsWith(ME_PATH + "/2fa");
	}

	public static boolean allowedBeforePasswordChange(String method, String path) {
		return (HttpMethod.GET.matches(method) && ME_PATH.equals(path))
				|| (HttpMethod.PATCH.matches(method) && PASSWORD_PATH.equals(path));
	}
}
