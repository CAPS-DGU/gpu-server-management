package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.Instant;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.auth.domain.RefreshToken;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.IssuedRefreshToken;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginRequest;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginResult;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.RefreshResult;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupRequest;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.TokenResponse;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.security.JwtProvider;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AuthInfo;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSummary;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 회원 가입 신청, 로그인, 토큰 재발급, 로그아웃.
 * 로그에는 사용자 id만 남기고 비밀번호와 토큰은 남기지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

	private final UserService userService;
	private final RefreshTokenService refreshTokenService;
	private final SignupRateLimiter signupRateLimiter;
	private final EventService eventService;
	private final JwtProvider jwtProvider;
	private final PasswordEncoder passwordEncoder;

	/** 가입 신청. 승인 대기 계정을 만들 뿐 로그인시키지 않는다. 관리자가 볼 수 있게 이벤트를 같은 트랜잭션에서 남긴다. */
	@Transactional
	public SignupResponse signup(SignupRequest request, String clientIp) {
		if (!signupRateLimiter.tryAcquire(clientIp)) {
			log.warn("가입 신청 횟수 초과 ip={}", clientIp);
			throw new ApiException(ErrorCode.TOO_MANY_REQUESTS);
		}
		User user = userService.registerPending(request.studentNo(), request.name(), request.password());
		eventService.recordSignupRequested(user.getStudentNo(), user.getName());
		log.info("가입 신청 접수 userId={}", user.getId());
		return SignupResponse.from(user);
	}

	/** 비밀번호를 먼저 확인하고, 맞을 때만 승인 대기·비활성 상태를 알려 준다. */
	@Transactional
	public LoginResult login(LoginRequest request) {
		User user = userService.findByStudentNo(request.studentNo()).orElse(null);
		if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			// 입력한 학번은 남기지 않는다. 학번 칸에 비밀번호를 잘못 넣는 일이 있다
			log.info("로그인 실패 userId={}", user == null ? "없음" : user.getId());
			throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
		}
		if (user.getStatus() == UserStatus.PENDING) {
			log.info("로그인 거절(승인 대기) userId={}", user.getId());
			throw new ApiException(ErrorCode.ACCOUNT_PENDING);
		}
		if (user.getStatus() == UserStatus.DISABLED) {
			log.info("로그인 거절(비활성 계정) userId={}", user.getId());
			throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
		}
		user.recordLogin(Instant.now());
		IssuedRefreshToken refreshToken = refreshTokenService.issue(user.getId());
		String accessToken = jwtProvider.createAccessToken(user.getId(), refreshToken.id());
		LoginResponse body = new LoginResponse(accessToken, jwtProvider.accessTtlSeconds(), UserSummary.from(user));
		log.info("로그인 userId={} sessionId={}", user.getId(), refreshToken.id());
		return new LoginResult(body, refreshToken.rawToken());
	}

	/** 리프레시 토큰을 새 값으로 바꾸고 액세스 토큰을 다시 준다. */
	@Transactional
	public RefreshResult refresh(String rawRefreshToken) {
		RefreshToken current = refreshTokenService.findValid(rawRefreshToken)
				.orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
		AuthInfo user = userService.findAuthInfo(current.getUserId())
				.filter(info -> info.status() == UserStatus.ACTIVE)
				.orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
		IssuedRefreshToken next = refreshTokenService.rotate(current);
		String accessToken = jwtProvider.createAccessToken(user.id(), next.id());
		log.debug("토큰 재발급 userId={} sessionId={}", user.id(), next.id());
		return new RefreshResult(new TokenResponse(accessToken, jwtProvider.accessTtlSeconds()), next.rawToken());
	}

	/** 쿠키의 토큰을 폐기한다. 없거나 이미 폐기된 토큰이어도 그냥 끝낸다. */
	@Transactional
	public void logout(String rawRefreshToken) {
		refreshTokenService.revoke(rawRefreshToken);
	}
}
