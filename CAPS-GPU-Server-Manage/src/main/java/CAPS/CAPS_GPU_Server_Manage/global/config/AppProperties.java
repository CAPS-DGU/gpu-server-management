package CAPS.CAPS_GPU_Server_Manage.global.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** application.yaml의 app.* 설정값. 값이 빠지거나 잘못되면 뜨는 단계에서 멈춘다. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@NotNull @Valid Jwt jwt, @NotNull @Valid Signup signup, @NotNull @Valid Auth auth) {

	/** 액세스 토큰의 서명 키와 토큰 수명 */
	public record Jwt(
			@NotBlank @Size(min = 32, message = "HS256 서명 키는 32바이트 이상이어야 합니다") String secret,
			@NotNull Duration accessTtl,
			@NotNull Duration refreshTtl) {
	}

	/** 회원 가입 요청 제한 */
	public record Signup(@Min(1) int maxPerIpPerHour) {
	}

	/** 리프레시 쿠키 설정 */
	public record Auth(boolean refreshCookieSecure) {
	}
}
