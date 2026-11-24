package CAPS.CAPS_GPU_Server_Manage.global.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Runner 연동 API(/internal/runner/**)의 토큰 검증. Authorization 헤더의 Bearer 값이 백엔드에 설정한 토큰과 일치해야 통과한다.
 * 토큰이 없거나 다르면 여기서 401을 반환한다. 백엔드에 토큰을 설정하지 않았으면 모든 요청을 거절한다.
 * 두 값의 SHA-256 해시를 상수 시간으로 비교한다. 비교에 걸린 시간으로 토큰의 내용이나 길이를 추측할 수 없게 하기 위해서다.
 */
public class InternalTokenFilter extends OncePerRequestFilter {

	private static final String BEARER = "Bearer ";

	/** 백엔드에 설정한 토큰의 SHA-256. 토큰을 설정하지 않은 백엔드에서는 null이다 */
	private final byte[] expectedDigest;
	/** 통과한 요청에 부여할 이름과 역할. Runner면 "RUNNER"다 */
	private final String client;
	private final HandlerExceptionResolver exceptionResolver;

	public InternalTokenFilter(String token, String client, HandlerExceptionResolver exceptionResolver) {
		this.expectedDigest = token == null || token.isBlank() ? null : sha256(token);
		this.client = client;
		this.exceptionResolver = exceptionResolver;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (!matches(request.getHeader(HttpHeaders.AUTHORIZATION))) {
			SecurityContextHolder.clearContext();
			exceptionResolver.resolveException(request, response, null, new ApiException(ErrorCode.TOKEN_INVALID));
			return;
		}
		UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
				client, null, List.of(new SimpleGrantedAuthority("ROLE_" + client)));
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
		chain.doFilter(request, response);
	}

	/** Authorization 헤더의 값이 백엔드의 토큰과 일치하는지. 토큰을 설정하지 않은 백엔드에서는 항상 false다. */
	boolean matches(String header) {
		if (expectedDigest == null || header == null || !header.startsWith(BEARER)) {
			return false;
		}
		return MessageDigest.isEqual(expectedDigest, sha256(header.substring(BEARER.length())));
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
