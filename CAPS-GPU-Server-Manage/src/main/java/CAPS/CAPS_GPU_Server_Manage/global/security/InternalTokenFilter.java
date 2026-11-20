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
 * 내부 API의 토큰 확인. Authorization 헤더의 Bearer 값이 서버에 넣어 둔 토큰과 같아야 지나간다.
 * 토큰이 없거나 다르면 여기서 401로 답한다. 서버에 토큰을 넣지 않았으면 무엇을 보내도 거절한다.
 * 비교는 두 값의 SHA-256을 시간이 일정한 비교로 맞춰 본다. 걸린 시간으로 토큰의 글자나 길이를 짐작할 수 없게 하려는 것이다.
 */
public class InternalTokenFilter extends OncePerRequestFilter {

	private static final String BEARER = "Bearer ";

	/** 서버에 넣어 둔 토큰의 SHA-256. 토큰을 넣지 않은 서버면 null이다 */
	private final byte[] expectedDigest;
	/** 통과한 요청에 붙일 이름과 역할. Runner면 "RUNNER"다 */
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

	/** Authorization 헤더의 값이 서버의 토큰과 맞는지. 토큰을 넣지 않은 서버에서는 늘 false다 */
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
