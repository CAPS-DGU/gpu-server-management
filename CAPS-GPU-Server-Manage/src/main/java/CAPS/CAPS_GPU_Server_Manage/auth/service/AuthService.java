package CAPS.CAPS_GPU_Server_Manage.auth.service;

import java.time.LocalDate;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import java.time.Clock;
import java.time.Duration;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.auth.dto.IssuedRefreshToken;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginRequest;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginResult;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.LoginSession;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.RefreshResult;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupRequest;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.SignupResponse;
import CAPS.CAPS_GPU_Server_Manage.auth.dto.TokenResponse;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.security.JwtProvider;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.roster.service.RosterService;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.captcha.CaptchaService;
import CAPS.CAPS_GPU_Server_Manage.twofactor.service.TwoFactorService;
import CAPS.CAPS_GPU_Server_Manage.roster.domain.Roster;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import CAPS.CAPS_GPU_Server_Manage.user.dto.AuthInfo;
import CAPS.CAPS_GPU_Server_Manage.user.dto.UserSummary;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.extern.slf4j.Slf4j;

/**
 * 가입 신청, 로그인, 토큰 재발급, 로그아웃.
 * 로그에는 비밀번호, 토큰, 입력한 학번을 남기지 않는다.
 */
@Slf4j
@Service
public class AuthService {

	private static final String TOO_MANY_LOGIN_FAILURES = "로그인에 여러 번 실패했습니다. 잠시 뒤에 다시 시도해 주세요.";

	private final UserService userService;
	private final LoginSessionService loginSessionService;
	private final SignupRateLimiter signupRateLimiter;
	private final PasswordAttemptLimiter passwordAttemptLimiter;
	private final EventService eventService;
	private final RosterService rosterService;
	private final TwoFactorService twoFactorService;
	private final CaptchaService captchaService;
	private final StringRedisTemplate redis;
	private final AppProperties appProperties;
	private final Clock clock;
	private final JwtProvider jwtProvider;
	private final PasswordEncoder passwordEncoder;
	/** 없는 학번으로 로그인할 때 대신 비교하는 해시. 백엔드가 시작될 때 임의의 값으로 하나 만들어 두며, 어느 계정의 해시도 아니다 */
	private final String unusedPasswordHash;

	public AuthService(UserService userService, LoginSessionService loginSessionService,
			SignupRateLimiter signupRateLimiter, PasswordAttemptLimiter passwordAttemptLimiter,
			EventService eventService, RosterService rosterService, TwoFactorService twoFactorService, CaptchaService captchaService, StringRedisTemplate redis, AppProperties appProperties, Clock clock, JwtProvider jwtProvider, PasswordEncoder passwordEncoder) {
		this.userService = userService;
		this.loginSessionService = loginSessionService;
		this.signupRateLimiter = signupRateLimiter;
		this.passwordAttemptLimiter = passwordAttemptLimiter;
		this.eventService = eventService;
		this.rosterService = rosterService;
		this.twoFactorService = twoFactorService;
		this.captchaService = captchaService;
		this.redis = redis;
		this.appProperties = appProperties;
		this.clock = clock;
		this.jwtProvider = jwtProvider;
		this.passwordEncoder = passwordEncoder;
		this.unusedPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

	/**
	 * 가입 신청. 계정을 만들고 로그인 처리는 하지 않는다. 관리자가 볼 수 있게 같은 트랜잭션에서 이벤트를 기록한다.
	 * 개인정보 수집·이용 안내에 동의한 판(Consent.VERSION)을 남긴다. 학번(과 이름)이 유효한 가입 명단에 있으면 바로 승인하고,
	 * 없으면 관리자의 승인을 기다린다(PENDING).
	 */
	@Transactional
	public SignupResponse signup(SignupRequest request, String clientIp) {
		if (!signupRateLimiter.tryAcquire(clientIp)) {
			log.warn("가입 신청 횟수 초과 ip={}", clientIp);
			throw new ApiException(ErrorCode.TOO_MANY_REQUESTS, "가입 신청이 너무 잦습니다. 잠시 뒤에 다시 시도해 주세요.");
		}
		if (captchaService.requiredForSignup()) {
			captchaService.verify(request.captcha());
		}
		User user = userService.registerPending(request.studentNo(), request.name(), request.password());
		user.recordConsent(Consent.VERSION, clock.instant());
		eventService.recordSignupRequested(user.getStudentNo(), user.getName());
		Optional<Roster> roster = rosterService.approveOnSignup(user);
		log.info("가입 신청 접수 userId={} roster={}", user.getId(), roster.map(Roster::getId).orElse(null));
		return SignupResponse.from(user, roster.map(Roster::getName).orElse(null));
	}

	/**
	 * 비밀번호를 먼저 확인하고, 맞을 때만 승인 대기나 비활성 상태를 알려 준다.
	 * 같은 학번이나 같은 IP에서 비밀번호를 여러 번 틀리면 한동안 로그인을 거절한다(429). 그동안에는 맞는 비밀번호도 거절한다.
	 */
	@Transactional
	public LoginResult login(LoginRequest request, String clientIp) {
		// 같은 학번의 최근 실패가 몇 번 이상이거나 같은 IP에서 많이 틀렸으면 사람 확인을 요구한다(처음 몇 번 틀린 사람은 보지 않는다)
		if (captchaService.requiredForLogin(passwordAttemptLimiter.recentAccountFailures(request.studentNo()),
				passwordAttemptLimiter.recentIpFailures(clientIp))) {
			captchaService.verify(request.captcha());
		}
		if (!passwordAttemptLimiter.tryAcquire(request.studentNo(), clientIp)) {
			log.warn("로그인 시도 제한 ip={}", clientIp);
			notifySigninPaused(request.studentNo());
			throw new ApiException(ErrorCode.TOO_MANY_REQUESTS, TOO_MANY_LOGIN_FAILURES);
		}
		User user = userService.findByStudentNo(request.studentNo()).orElse(null);
		// 없는 학번이어도 해시를 한 번 비교한다. 응답까지 걸린 시간으로 학번이 있는지 알 수 없게 하기 위해서다
		boolean matched = passwordEncoder.matches(request.password(),
				user == null ? unusedPasswordHash : user.getPasswordHash());
		if (user == null || !matched) {
			// 입력한 학번은 남기지 않는다. 학번 입력란에 비밀번호를 잘못 입력하는 경우가 있다
			log.info("로그인 실패 userId={}", user == null ? "없음" : user.getId());
			throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
		}
		// 비밀번호가 맞았다. 아래에서 승인 대기나 비활성으로 거절되더라도 틀린 횟수로 세지 않는다
		passwordAttemptLimiter.succeeded(request.studentNo(), clientIp);
		if (user.getStatus() == UserStatus.PENDING) {
			log.info("로그인 거절(승인 대기) userId={}", user.getId());
			throw new ApiException(ErrorCode.ACCOUNT_PENDING);
		}
		if (user.getStatus() == UserStatus.DISABLED) {
			log.info("로그인 거절(비활성 계정) userId={}", user.getId());
			throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
		}
		if (user.isDormant()) {
			log.info("로그인 거절(휴면 계정) userId={}", user.getId());
			throw new ApiException(ErrorCode.ACCOUNT_DORMANT);
		}
		if (user.initialPasswordExpiredAt(clock.instant())) {
			log.info("로그인 거절(초기 비밀번호 기간 지남) userId={}", user.getId());
			throw new ApiException(ErrorCode.INITIAL_PASSWORD_EXPIRED);
		}
		if (user.isTwoFactorEnabled()) {
			log.info("로그인 2단계 요청 userId={}", user.getId());
			return new LoginResult(LoginResponse.challenge(twoFactorService.createChallenge(user.getId()),
					TwoFactorService.CHALLENGE_TTL.toSeconds()), null);
		}
		return issue(user);
	}

	/**
	 * 로그인 2단계. 비밀번호 단계에서 받은 challenge와 인증 앱의 코드(또는 복구 코드)를 확인하고 로그인을 끝낸다.
	 * challenge 하나에 코드는 5번까지만 받는다.
	 */
	@Transactional
	public LoginResult loginSecondStep(String challenge, String code) {
		Long userId = twoFactorService.completeChallenge(challenge, code);
		User user = userService.findById(userId);
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw new ApiException(switch (user.getStatus()) {
				case PENDING -> ErrorCode.ACCOUNT_PENDING;
				case DORMANT -> ErrorCode.ACCOUNT_DORMANT;
				default -> ErrorCode.ACCOUNT_DISABLED;
			});
		}
		return issue(user);
	}

	/**
	 * 비밀번호를 여러 번 틀려 로그인을 멈춘 계정의 주인에게 알린다(창 하나에 한 번). 없는 학번이면 아무것도 하지 않는다.
	 * 알림 기록이 실패해도 로그인 거절은 그대로 한다.
	 */
	private void notifySigninPaused(String studentNo) {
		try {
			Duration window = appProperties.auth().passwordAttempts().window();
			userService.findByStudentNo(studentNo).ifPresent(user -> {
				if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("signin-paused:" + user.getId(), "1", window))) {
					eventService.recordSigninPaused(user, window.toMinutes());
				}
			});
		} catch (RuntimeException e) {
			log.warn("로그인 중지 알림을 남기지 못함", e);
		}
	}

	private LoginResult issue(User user) {
		user.recordLogin(Instant.now());
		IssuedRefreshToken refreshToken = loginSessionService.issue(user.getId());
		String accessToken = jwtProvider.createAccessToken(user.getId(), refreshToken.id());
		boolean setupRequired = twoFactorService.isRequired(user.getRole()) && !user.isTwoFactorEnabled();
		LoginResponse body = new LoginResponse(accessToken, jwtProvider.accessTtlSeconds(), UserSummary.from(user), null,
				setupRequired ? Boolean.TRUE : null);
		log.info("로그인 userId={} sessionId={}", user.getId(), refreshToken.id());
		return new LoginResult(body, refreshToken.rawToken());
	}

	/** 리프레시 토큰을 새 값으로 바꾸고 액세스 토큰을 다시 발급한다. 로그인 세션은 그대로 이어진다. */
	@Transactional
	public RefreshResult refresh(String rawRefreshToken) {
		LoginSession current = loginSessionService.find(rawRefreshToken)
				.orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
		AuthInfo user = userService.findAuthInfo(current.userId())
				.filter(info -> info.status() == UserStatus.ACTIVE)
				.orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
		IssuedRefreshToken next = loginSessionService.rotate(rawRefreshToken);
		String accessToken = jwtProvider.createAccessToken(user.id(), next.id());
		log.debug("토큰 재발급 userId={} sessionId={}", user.id(), next.id());
		return new RefreshResult(new TokenResponse(accessToken, jwtProvider.accessTtlSeconds()), next.rawToken());
	}

	/** 쿠키의 토큰이 속한 로그인 세션을 삭제한다. 토큰이 없거나 유효하지 않아도 오류 없이 끝낸다. */
	@Transactional
	public void logout(String rawRefreshToken) {
		loginSessionService.revoke(rawRefreshToken);
	}
}
