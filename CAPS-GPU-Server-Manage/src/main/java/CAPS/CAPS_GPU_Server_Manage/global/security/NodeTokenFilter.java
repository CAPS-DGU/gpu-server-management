package CAPS.CAPS_GPU_Server_Manage.global.security;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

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
 * 장비별 토큰 검증. 연결 보고를 뺀 Runner 연동 API(/internal/runner/**)에 적용한다.
 * Authorization 헤더의 Bearer 값의 SHA-256으로 장비를 찾고, 찾으면 그 장비의 RunnerNode를 인증 정보로 둔다.
 * 해시로 찾으므로 토큰 원문을 비교하지 않고, 응답 시간으로 토큰을 추측할 수 없다. 찾지 못하면 401을 반환한다.
 */
public class NodeTokenFilter extends OncePerRequestFilter {

	private static final String BEARER = "Bearer ";

	/** 토큰 해시로 장비 id를 찾는다(NodeRepository) */
	private final Function<String, Optional<Long>> nodeIdByTokenHash;
	private final HandlerExceptionResolver exceptionResolver;

	public NodeTokenFilter(Function<String, Optional<Long>> nodeIdByTokenHash,
			HandlerExceptionResolver exceptionResolver) {
		this.nodeIdByTokenHash = nodeIdByTokenHash;
		this.exceptionResolver = exceptionResolver;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		Optional<Long> nodeId = header == null || !header.startsWith(BEARER) || header.length() == BEARER.length()
				? Optional.empty()
				: nodeIdByTokenHash.apply(NodeTokens.hash(header.substring(BEARER.length())));
		if (nodeId.isEmpty()) {
			SecurityContextHolder.clearContext();
			exceptionResolver.resolveException(request, response, null, new ApiException(ErrorCode.TOKEN_INVALID));
			return;
		}
		UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
				new RunnerNode(nodeId.get()), null, List.of(new SimpleGrantedAuthority("ROLE_RUNNER")));
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
		chain.doFilter(request, response);
	}
}
