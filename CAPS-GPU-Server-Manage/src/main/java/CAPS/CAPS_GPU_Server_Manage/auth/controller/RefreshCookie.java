package CAPS.CAPS_GPU_Server_Manage.auth.controller;

import java.time.Duration;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;

/** 리프레시 토큰 쿠키. /api/v1/auth 하위 경로로만 전송되고 스크립트에서 읽을 수 없다. */
@Component
public class RefreshCookie {

	public static final String NAME = "refresh_token";
	private static final String PATH = "/api/v1/auth";

	private final boolean secure;
	private final Duration maxAge;

	public RefreshCookie(AppProperties appProperties) {
		this.secure = appProperties.auth().refreshCookieSecure();
		this.maxAge = appProperties.jwt().refreshTtl();
	}

	public ResponseCookie issue(String rawToken) {
		return build(rawToken, maxAge);
	}

	/** 브라우저가 쿠키를 삭제하도록 값이 비어 있고 유효 시간이 0인 쿠키를 만든다. */
	public ResponseCookie clear() {
		return build("", Duration.ZERO);
	}

	private ResponseCookie build(String value, Duration age) {
		return ResponseCookie.from(NAME, value)
				.httpOnly(true)
				.secure(secure)
				.sameSite("Strict")
				.path(PATH)
				.maxAge(age)
				.build();
	}
}
