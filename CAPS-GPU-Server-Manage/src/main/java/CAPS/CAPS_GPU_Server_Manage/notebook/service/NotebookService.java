package CAPS.CAPS_GPU_Server_Manage.notebook.service;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.notebook.dto.NotebookLink;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import lombok.RequiredArgsConstructor;

/**
 * 브라우저에서 여는 JupyterLab의 입장과 요청 인증.
 *
 * <p>콘솔에서 소유자가 일회용 입장권을 받고(open), 노트북 호스트의 프록시(Caddy forward_auth)가 요청마다 authorize를 부른다.
 * 입장권으로 들어오면 인스턴스 경로에만 유효한 세션 쿠키를 주고, 그 뒤의 요청은 쿠키로 확인한다.
 * 허용하면 프록시가 보낼 곳(EC2 루프백의 노트북 터널 포트)과 Jupyter 토큰을 응답 헤더로 알려 준다. 토큰은 브라우저에 가지 않는다.
 * 입장권과 세션은 Redis에 해시로만 저장한다.</p>
 */
@Service
@RequiredArgsConstructor
public class NotebookService {

	public static final String COOKIE = "nb_s";
	private static final String TICKET = "notebook:ticket:";
	private static final String SESSION = "notebook:session:";
	private static final Pattern INSTANCE_PATH = Pattern.compile("^/i/(\\d{1,18})/");
	private static final SecureRandom RANDOM = new SecureRandom();

	private final InstanceRepository instanceRepository;
	private final StringRedisTemplate redis;
	private final AppProperties properties;
	private final Clock clock;

	/** 입장한 뒤 갈 곳. 정해진 값만 받는다(임의 경로를 받지 않는다) */
	public enum Target {
		LAB("lab"), TENSORBOARD("proxy/6006/");

		private final String path;

		Target(String path) {
			this.path = path;
		}

		public static Target parse(String value) {
			return "tensorboard".equalsIgnoreCase(value) ? TENSORBOARD : LAB;
		}
	}

	/** 소유자에게 일회용 입장권이 붙은 노트북 주소를 준다. 실행 중이고 노트북 터널이 있는 인스턴스만 열 수 있다 */
	@Transactional(readOnly = true)
	public NotebookLink open(Long userId, Long instanceId, Target target) {
		Instance instance = instanceRepository.findById(instanceId)
				.filter(found -> found.getUser().getId().equals(userId))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!properties.notebook().enabled() || !open(instance)) {
			throw new ApiException(ErrorCode.NOTEBOOK_UNAVAILABLE);
		}
		String ticket = randomToken();
		Duration ttl = properties.notebook().ticketTtl();
		redis.opsForValue().set(TICKET + sha256(ticket), instanceId + ":" + userId, ttl);
		return new NotebookLink("https://" + properties.notebook().host() + AppProperties.Notebook.basePath(instanceId)
				+ "?ticket=" + ticket + (target == Target.TENSORBOARD ? "&target=tensorboard" : ""), clock.instant().plus(ttl));
	}

	/**
	 * 노트북 호스트에 온 요청 하나를 판정한다. forwardedUri는 원래 요청의 경로와 쿼리, cookieHeader는 원래 요청의 Cookie 헤더다.
	 */
	@Transactional(readOnly = true)
	public Decision authorize(String forwardedUri, String cookieHeader) {
		String uri = forwardedUri == null ? "" : forwardedUri;
		int q = uri.indexOf('?');
		String path = q < 0 ? uri : uri.substring(0, q);
		String query = q < 0 ? "" : uri.substring(q + 1);
		Matcher matcher = INSTANCE_PATH.matcher(path);
		if (!properties.notebook().enabled() || !matcher.find()) {
			return Decision.deny(null);
		}
		long instanceId = Long.parseLong(matcher.group(1));

		String ticket = queryParam(query, "ticket");
		if (ticket != null) {
			Optional<Long> userId = owner(redis.opsForValue().getAndDelete(TICKET + sha256(ticket)), instanceId);
			Optional<Instance> instance = userId.flatMap(id -> usable(instanceId, id));
			if (instance.isEmpty()) {
				return Decision.deny(instanceId);
			}
			String session = randomToken();
			Duration ttl = properties.notebook().sessionTtl();
			redis.opsForValue().set(SESSION + sha256(session), instanceId + ":" + userId.get(), ttl);
			ResponseCookie cookie = ResponseCookie.from(COOKIE, session)
					.httpOnly(true).secure(true).sameSite("Lax")
					.path(AppProperties.Notebook.basePath(instanceId)).maxAge(ttl)
					.build();
			Target target = Target.parse(queryParam(query, "target"));
			return Decision.login(AppProperties.Notebook.basePath(instanceId) + target.path, cookie.toString());
		}

		String session = cookie(cookieHeader, COOKIE);
		if (session == null) {
			return Decision.deny(instanceId);
		}
		Optional<Instance> instance = owner(redis.opsForValue().get(SESSION + sha256(session)), instanceId)
				.flatMap(userId -> usable(instanceId, userId));
		return instance
				.map(found -> Decision.allow("127.0.0.1:" + found.getNotebookTunnelPort(), found.getJupyterToken()))
				.orElseGet(() -> Decision.deny(instanceId));
	}

	/** 판정 결과. allow면 upstream과 token이, login이면 location과 setCookie가, deny면 돌려보낼 콘솔 주소가 있다 */
	public record Decision(Kind kind, String upstream, String token, String location, String setCookie, Long instanceId) {

		public enum Kind { ALLOW, LOGIN, DENY }

		static Decision allow(String upstream, String token) {
			return new Decision(Kind.ALLOW, upstream, token, null, null, null);
		}

		static Decision login(String location, String setCookie) {
			return new Decision(Kind.LOGIN, null, null, location, setCookie, null);
		}

		static Decision deny(Long instanceId) {
			return new Decision(Kind.DENY, null, null, null, null, instanceId);
		}
	}

	/** 거절한 요청을 보낼 콘솔 주소(인스턴스 상세, 모르면 목록) */
	public String consoleUrl(Long instanceId) {
		return "https://" + properties.access().host() + "/instances" + (instanceId == null ? "" : "/" + instanceId);
	}

	private Optional<Instance> usable(long instanceId, long userId) {
		return instanceRepository.findById(instanceId)
				.filter(instance -> instance.getUser().getId() == userId)
				.filter(instance -> instance.getUser().getStatus() == UserStatus.ACTIVE)
				// 이용 기간이 끝난 계정은 이미 열린 노트북 쿠키로도 들어오지 못한다(인스턴스가 멈추기 전이라도)
				.filter(instance -> !instance.getUser().accessEndedOn(java.time.LocalDate.now(clock.withZone(CAPS.CAPS_GPU_Server_Manage.user.service.UserService.SEOUL))))
				.filter(NotebookService::open);
	}

	private static boolean open(Instance instance) {
		return instance.getStatus() == InstanceStatus.RUNNING && instance.getNotebookTunnelPort() != null
				&& instance.getJupyterToken() != null;
	}

	/** "인스턴스id:사용자id" 값이 이 인스턴스의 것이면 사용자 id */
	private static Optional<Long> owner(String value, long instanceId) {
		if (value == null) {
			return Optional.empty();
		}
		String[] parts = value.split(":", 2);
		try {
			return parts.length == 2 && Long.parseLong(parts[0]) == instanceId
					? Optional.of(Long.parseLong(parts[1])) : Optional.empty();
		} catch (NumberFormatException e) {
			return Optional.empty();
		}
	}

	private static String queryParam(String query, String name) {
		for (String pair : query.split("&")) {
			int eq = pair.indexOf('=');
			if (eq > 0 && pair.substring(0, eq).equals(name)) {
				String value = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
				return value.isEmpty() ? null : value;
			}
		}
		return null;
	}

	private static String cookie(String header, String name) {
		if (header == null) {
			return null;
		}
		for (String part : header.split(";")) {
			String trimmed = part.strip();
			if (trimmed.startsWith(name + "=")) {
				String value = trimmed.substring(name.length() + 1);
				return value.isEmpty() ? null : value;
			}
		}
		return null;
	}

	private static String randomToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
