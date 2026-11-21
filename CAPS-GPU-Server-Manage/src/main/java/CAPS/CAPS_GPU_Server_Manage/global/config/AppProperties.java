package CAPS.CAPS_GPU_Server_Manage.global.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.validation.annotation.Validated;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** application.yaml의 app.* 설정값. 값이 빠지거나 잘못되면 뜨는 단계에서 멈춘다. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@NotNull @Valid Jwt jwt, @NotNull @Valid Signup signup, @NotNull @Valid Auth auth,
		@NotNull @Valid Access access, @NotNull @Valid Instance instance, @NotNull @Valid Tier tier,
		@NotNull @Valid Node node, @NotNull @Valid Runner runner, @NotNull @Valid Credit credit,
		@DefaultValue Push push) {

	/**
	 * 액세스 토큰의 서명 키와 토큰 수명.
	 * 서명 키의 길이는 여기서 검사하지 않는다. 설정값 검사에 걸리면 뜨다가 멈출 때의 오류 글에 그 값이 그대로 찍히기 때문이다.
	 * 길이는 키를 쓰는 JwtProvider가 값을 드러내지 않고 본다
	 */
	public record Jwt(
			@NotBlank String secret,
			@NotNull Duration accessTtl,
			@NotNull Duration refreshTtl) {
	}

	/** 회원 가입 요청 제한 */
	public record Signup(@Min(1) int maxPerIpPerHour) {
	}

	/** 리프레시 쿠키 설정과 비밀번호 시도 제한 */
	public record Auth(boolean refreshCookieSecure, @NotNull @Valid PasswordAttempts passwordAttempts) {

		/**
		 * 비밀번호를 틀린 횟수의 한도. window 안에 그만큼 틀리면 그 시간이 지날 때까지 그 계정(또는 그 IP)의 로그인과
		 * 비밀번호 변경을 받지 않는다
		 */
		public record PasswordAttempts(@NotNull Duration window, @Min(1) int maxFailuresPerAccount,
				@Min(1) int maxFailuresPerIp) {
		}
	}

	/** 인스턴스 접속 안내. 화면에는 GET /config로 내려간다. 접속 주소는 환경마다 달라 기본값이 없다 */
	public record Access(
			@NotBlank(message = "접속 주소(ACCESS_HOST)가 비어 있습니다") String host,
			@NotBlank String sshCommandTemplate) {
	}

	/** 인스턴스 제한 */
	public record Instance(@NotNull @Valid MaxActive maxActive) {

		/** 한 사람이 동시에 띄울 수 있는 인스턴스 수. 수강생과 그 밖의 역할이 다르다 */
		public record MaxActive(@Min(1) int student, @Name("default") @Min(1) int defaultLimit) {

			public int forRole(Role role) {
				return role == Role.STUDENT ? student : defaultLimit;
			}
		}
	}

	/** 카드 나누기. 자리의 합이 풀에 들어가는지 볼 때 자리마다 봐주는 양(MiB)이다 */
	public record Tier(@Min(0) int smallerToleranceMib) {
	}

	/** 장비. 마지막 보고가 이 시간(초)보다 오래되면 보고가 끊긴 것으로 본다 */
	public record Node(@Min(1) int offlineSeconds) {
	}

	/**
	 * Runner 연동. requestTimeoutSeconds(초) 안에 Runner가 가져가지 않은 인스턴스 요청은 시작 실패로 끝낸다.
	 * apiToken은 Runner가 내부 API(/internal/runner/**)를 부를 때 보내는 토큰이다.
	 * 비밀 값이라 기본값이 없고, 넣지 않은 서버는 그 API를 모두 거절한다.
	 * 길이(32자 이상)는 서명 키와 같은 이유로 여기서 검사하지 않고, 토큰을 쓰는 SecurityConfig가 본다
	 */
	public record Runner(@Min(1) int requestTimeoutSeconds, String apiToken) {

		/** 빈 값으로 넣은 것도 없는 것으로 본다 */
		public Runner {
			apiToken = apiToken == null || apiToken.isBlank() ? null : apiToken.strip();
		}
	}

	/** 크레딧. enforce를 켜면 추정 잔액이 0 이하인 사용자는 새 인스턴스를 만들 수 없다. 꺼 두면 기록만 하고 잔액이 0 아래로 내려갈 수 있다 */
	public record Credit(boolean enforce) {
	}

	/** 웹 푸시. 공개 키를 넣지 않은 서버는 푸시를 쓰지 않는다 */
	public record Push(String publicKey) {

		/** 빈 값으로 넣은 것도 없는 것으로 본다 */
		public Push {
			publicKey = publicKey == null || publicKey.isBlank() ? null : publicKey.strip();
		}
	}
}
