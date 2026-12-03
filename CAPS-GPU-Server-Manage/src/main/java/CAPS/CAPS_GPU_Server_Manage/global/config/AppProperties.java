package CAPS.CAPS_GPU_Server_Manage.global.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.validation.annotation.Validated;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** application.yaml의 app.* 설정값. 필수 값이 없거나 형식이 잘못되면 애플리케이션이 시작되지 않는다. */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@NotNull @Valid Jwt jwt, @NotNull @Valid Signup signup, @NotNull @Valid Auth auth,
		@NotNull @Valid Access access, @NotNull @Valid Instance instance, @NotNull @Valid Tier tier,
		@NotNull @Valid Node node, @NotNull @Valid Runner runner, @NotNull @Valid Credit credit,
		@DefaultValue Push push, @DefaultValue Gateway gateway, @DefaultValue @Valid Storage storage,
		@DefaultValue @Valid Notebook notebook, @DefaultValue @Valid Captcha captcha) {

	/**
	 * 액세스 토큰의 서명 키와 토큰 유효 시간.
	 * 서명 키의 길이는 여기서 검사하지 않는다. 설정값 검증에 실패하면 시작 오류 메시지에 값이 그대로 출력되기 때문이다.
	 * 길이는 키를 사용하는 JwtProvider가 값을 노출하지 않고 검사한다.
	 */
	public record Jwt(
			@NotBlank String secret,
			@NotNull Duration accessTtl,
			@NotNull Duration refreshTtl) {
	}

	/** 가입 신청 횟수 제한 */
	public record Signup(@Min(1) int maxPerIpPerHour) {
	}

	/**
	 * 리프레시 쿠키 설정과 비밀번호 시도 제한. refreshReuseWindow가 0보다 크면 방금 바꾼 리프레시 토큰을 그 시간 안에 한 번 더 받는다
	 * (응답이 네트워크에서 사라졌거나 탭 둘이 동시에 갱신해도 로그아웃되지 않게). 0이면 바꾼 토큰은 바로 쓸 수 없다.
	 * requireTwoFactorForAdmins를 켜면 2단계 로그인을 설정하지 않은 관리자는
	 * 설정하기 전까지 관리자 API를 쓸 수 없다(설정 화면과 내 정보만 쓸 수 있다).
	 */
	public record Auth(boolean refreshCookieSecure, @NotNull @Valid PasswordAttempts passwordAttempts,
			@DefaultValue("false") boolean requireTwoFactorForAdmins, @DefaultValue("20s") Duration refreshReuseWindow) {

		/**
		 * 비밀번호를 틀린 횟수의 한도. 최근 window 동안 틀린 횟수가 한도에 도달해 있으면 계정(또는 IP)의 로그인과
		 * 비밀번호 변경을 거절한다.
		 */
		public record PasswordAttempts(@NotNull Duration window, @Min(1) int maxFailuresPerAccount,
				@Min(1) int maxFailuresPerIp) {
		}
	}

	/**
	 * 인스턴스 접속 안내. 화면에는 GET /config로 전달한다. 접속 주소는 환경마다 달라 기본값이 없다.
	 * gatewayPublicKey는 SSH 게이트웨이가 인스턴스에 접속할 때 쓰는 공개 키다. 설정하면 Runner에 보내는 인스턴스의 허용 키 목록에 더한다.
	 * 사용자는 게이트웨이에서 자기 키로 확인받고, 게이트웨이가 이 키로 인스턴스에 접속한다.
	 */
	public record Access(
			@NotBlank(message = "접속 주소(ACCESS_HOST)가 비어 있습니다") String host,
			@NotBlank String sshCommandTemplate,
			String gatewayPublicKey,
			/** 화면에 보이는 문의처(이메일이나 방 번호 등). 비우면 화면은 "관리자에게 문의"라고만 쓴다 */
			String supportContact) {

		/** 빈 값도 설정하지 않은 것으로 본다. */
		public Access {
			gatewayPublicKey = gatewayPublicKey == null || gatewayPublicKey.isBlank() ? null : gatewayPublicKey.strip();
			supportContact = supportContact == null || supportContact.isBlank() ? null : supportContact.strip();
		}
	}

	/**
	 * 인스턴스 제한. 서버의 보고가 lostAfter보다 오래 끊긴 활성 인스턴스는 "연락 끊김(lost)"으로 표시하고,
	 * 사용자의 동시 인스턴스 수에 세지 않는다(그동안 과금도 하지 않는다). 상태는 바꾸지 않으며, 서버가 돌아오면 runner가 실제 상태를 알린다.
	 */
	public record Instance(@NotNull @Valid MaxActive maxActive, @DefaultValue("10m") Duration lostAfter) {

		/** 한 사람이 동시에 실행할 수 있는 인스턴스 수. 수강생과 그 밖의 역할이 다르다. */
		public record MaxActive(@Min(1) int student, @Name("default") @Min(1) int defaultLimit) {

			public int forRole(Role role) {
				return role == Role.STUDENT ? student : defaultLimit;
			}
		}
	}

	/**
	 * 카드 나누기. 한 카드에 지정한 자리들의 메모리 필요량 합계가 카드의 풀(나눠 줄 수 있는 메모리)에 들어가는지 검사할 때,
	 * 자리마다 이 값(MiB)만큼 모자라는 것은 허용한다.
	 */
	public record Tier(@Min(0) int smallerToleranceMib) {
	}

	/**
	 * 장비. 마지막 보고가 이 시간(초)보다 오래되면 보고가 끊긴 것으로 본다.
	 * 백엔드가 시작한 뒤 startupGrace 동안은 끊김을 판정하지 않는다(그동안 runner들이 다시 연결한다). 백엔드가 멈춰 있던 시간은
	 * 다시 온 첫 보고가 BACKEND_RESTART 끊김으로 남긴다.
	 */
	public record Node(@Min(1) int offlineSeconds, @DefaultValue("40s") Duration startupGrace) {
	}

	/**
	 * Runner 연동. requestTimeoutSeconds(초) 안에 Runner가 가져가지 않은 인스턴스 요청은 시작 실패로 처리한다.
	 * apiToken은 Runner가 Runner 연동 API(/internal/runner/**)를 호출할 때 보내는 토큰이다.
	 * 비밀 값이라 기본값이 없고, 설정하지 않은 백엔드는 Runner 연동 API 요청을 모두 거절한다.
	 * 길이(32자 이상)는 서명 키와 같은 이유로 여기서 검사하지 않고, 토큰을 사용하는 SecurityConfig가 검사한다.
	 * 이 토큰은 연결 보고에만 쓰고, 그 밖의 Runner 연동 API는 연결 보고로 발급한 장비별 토큰으로 호출한다.
	 * tunnelPortStart ~ tunnelPortEnd는 인스턴스의 역방향 터널이 EC2 루프백에서 쓰는 포트 범위다.
	 */
	public record Runner(@Min(1) int requestTimeoutSeconds, String apiToken,
			@DefaultValue("20000") @Min(1024) @Max(65535) int tunnelPortStart,
			@DefaultValue("29999") @Min(1024) @Max(65535) int tunnelPortEnd) {

		/** 빈 값도 설정하지 않은 것으로 본다. */
		public Runner {
			apiToken = apiToken == null || apiToken.isBlank() ? null : apiToken.strip();
		}
	}

	/** 사용자 홈. 마지막으로 쓴 뒤 homeRetentionDays일이 지나고 쓰는 인스턴스가 없는 홈은 삭제를 요청한다. */
	public record Storage(@DefaultValue("90") @Min(1) int homeRetentionDays) {
	}

	/**
	 * SSH 게이트웨이. apiToken은 게이트웨이가 접속 경로 조회 API(/internal/gateway/**)를 호출할 때 보내는 토큰이다.
	 * 비밀 값이라 기본값이 없고, 설정하지 않은 백엔드는 이 API 요청을 모두 거절한다. 길이(32자 이상)는 SecurityConfig가 검사한다.
	 */
	public record Gateway(String apiToken) {

		public Gateway {
			apiToken = apiToken == null || apiToken.isBlank() ? null : apiToken.strip();
		}
	}

	/**
	 * 사람인지 확인. provider가 POW(기본)면 브라우저가 1초쯤 계산해야 풀리는 문제를 내고 답을 확인한다. 외부 서비스를 쓰지 않는다.
	 * OFF면 확인하지 않는다. 다른 방식(예: Google reCAPTCHA)은 CaptchaProvider에 더할 자리를 두었다.
	 * signup이 켜져 있으면 가입 신청마다 필요하고, 로그인은 같은 학번의 최근 실패가 failuresBeforeLogin번 이상이거나
	 * 같은 IP의 최근 실패가 failuresBeforeLoginPerIp번 이상일 때만 필요하다. 교내망은 여러 사람이 공인 IP 하나를 쓰므로 IP 기준은 넉넉하게 둔다.
	 * maxNumber가 클수록 풀기 오래 걸린다(평균 maxNumber/2번의 SHA-256).
	 */
	public record Captcha(@DefaultValue("POW") CAPS.CAPS_GPU_Server_Manage.captcha.CaptchaProvider provider,
			@DefaultValue("true") boolean signup, @DefaultValue("3") @Min(1) int failuresBeforeLogin,
			@DefaultValue("20") @Min(1) int failuresBeforeLoginPerIp,
			@DefaultValue("150000") @Min(1) int maxNumber, @DefaultValue("5m") Duration ttl) {
	}

	/**
	 * 브라우저에서 여는 JupyterLab. host는 노트북 프록시의 호스트 이름(예: nb.example.com)이며, 설정하지 않으면 기능을 끄고
	 * 인스턴스는 SSH만 연다. 노트북 터널 포트 범위는 SSH 터널 포트 범위(app.runner)와 겹치면 안 된다.
	 * ticketTtl은 콘솔에서 받은 일회용 입장권의 유효 시간, sessionTtl은 노트북 호스트의 쿠키 세션 유효 시간이다.
	 */
	public record Notebook(String host,
			@DefaultValue("30000") @Min(1024) @Max(65535) int tunnelPortStart,
			@DefaultValue("39999") @Min(1024) @Max(65535) int tunnelPortEnd,
			@DefaultValue("60s") Duration ticketTtl,
			@DefaultValue("12h") Duration sessionTtl) {

		public Notebook {
			host = host == null || host.isBlank() ? null : host.strip();
		}

		public boolean enabled() {
			return host != null;
		}

		/** 노트북 호스트에서 인스턴스의 경로. JupyterLab의 base_url이다 */
		public static String basePath(Long instanceId) {
			return "/i/" + instanceId + "/";
		}
	}

	/**
	 * 크레딧. enforce를 켜면 추정 잔액(정산된 잔액에서 과금 중인 인스턴스의 사용분을 뺀 값)이 0 이하인 사용자는
	 * 새 인스턴스를 만들 수 없고, 실행 중에 크레딧을 다 쓰면 플랫폼이 그 사용자의 인스턴스를 중지한다. 끄면 둘 다 하지 않는다.
	 * 어느 쪽이든 잔액은 0 아래로 내려가지 않는다(정산은 남은 잔액까지만 차감한다).
	 */
	public record Credit(boolean enforce) {
	}

	/** 웹 푸시. 공개 키를 설정하지 않은 백엔드는 푸시를 사용하지 않는다. */
	public record Push(String publicKey) {

		/** 빈 값도 설정하지 않은 것으로 본다. */
		public Push {
			publicKey = publicKey == null || publicKey.isBlank() ? null : publicKey.strip();
		}
	}
}
