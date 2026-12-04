package CAPS.CAPS_GPU_Server_Manage.node.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.dto.RunnerRelease;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 이 저장소의 릴리스 목록을 GitHub에서 읽는다. 관리자 콘솔이 승인할 릴리스를 고를 때 쓴다.
 *
 * <p>
 * 브라우저가 GitHub을 직접 부르지 않게 한 것은 웹의 콘텐츠 보안 정책(connect-src 'self')을 그대로 두기 위해서다. 주소는 설정으로
 * 정해져 있고 요청에서 받지 않는다. 공개 API를 인증 없이 부르므로(시간당 60회) 결과를 5분 동안 기억한다.
 */
@Slf4j
@Component
public class RunnerReleaseCatalog {

	private static final Duration FRESH = Duration.ofMinutes(5);
	private static final Pattern VERSION = Pattern.compile("^v\\d+\\.\\d+\\.\\d+(-[0-9A-Za-z.]+)?$");
	private static final Pattern SHA256 = Pattern.compile("^sha256:([0-9a-f]{64})$");

	private final ObjectMapper objectMapper;
	private final String listUrl;
	private final String downloadPrefix;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private volatile Cached cached;

	public RunnerReleaseCatalog(ObjectMapper objectMapper,
			@Value("${app.release.list-url:https://api.github.com/repos/CAPS-DGU/gpu-server-management/releases?per_page=30}") String listUrl,
			@Value("${app.release.download-prefix:https://github.com/CAPS-DGU/gpu-server-management/releases/download/}") String downloadPrefix) {
		this.objectMapper = objectMapper;
		this.listUrl = listUrl;
		this.downloadPrefix = downloadPrefix;
	}

	/** 최근 릴리스(새것부터). 초안과 Runner 릴리스가 아닌 것(HAMi 라이브러리 등)은 뺀다. */
	public List<RunnerRelease> list() {
		Cached current = cached;
		if (current != null && current.at().plus(FRESH).isAfter(Instant.now())) {
			return current.releases();
		}
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(listUrl)).timeout(Duration.ofSeconds(10))
					.header("Accept", "application/vnd.github+json").header("User-Agent", "gpu-server-management-backend")
					.GET().build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				log.warn("릴리스 목록 응답 {}", response.statusCode());
				throw new ApiException(ErrorCode.RELEASE_LIST_UNAVAILABLE);
			}
			List<GithubRelease> body = objectMapper.readValue(response.body(), new TypeReference<List<GithubRelease>>() {
			});
			List<RunnerRelease> releases = toReleases(body);
			cached = new Cached(Instant.now(), releases);
			return releases;
		} catch (IOException | JacksonException e) {
			log.warn("릴리스 목록을 읽지 못함: {}", e.toString());
			throw new ApiException(ErrorCode.RELEASE_LIST_UNAVAILABLE);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ApiException(ErrorCode.RELEASE_LIST_UNAVAILABLE);
		}
	}

	private List<RunnerRelease> toReleases(List<GithubRelease> body) {
		List<RunnerRelease> releases = new ArrayList<>();
		for (GithubRelease release : body) {
			String tag = release.tagName();
			if (release.draft() || tag == null || !VERSION.matcher(tag).matches()) {
				continue;
			}
			String bundleUrl = null;
			String sha256 = null;
			for (GithubAsset asset : release.assets() == null ? List.<GithubAsset>of() : release.assets()) {
				if (("tfx-runner-" + tag + "-linux-amd64.tar.gz").equals(asset.name()) && asset.url() != null
						&& asset.url().startsWith(downloadPrefix + tag + "/")) {
					bundleUrl = asset.url();
					var digest = SHA256.matcher(asset.digest() == null ? "" : asset.digest());
					sha256 = digest.matches() ? digest.group(1) : null;
				}
			}
			releases.add(new RunnerRelease(tag, release.publishedAt(), release.prerelease(), bundleUrl, sha256));
		}
		return List.copyOf(releases);
	}

	private record Cached(Instant at, List<RunnerRelease> releases) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record GithubRelease(@JsonProperty("tag_name") String tagName, @JsonProperty("published_at") Instant publishedAt,
			boolean draft, boolean prerelease, List<GithubAsset> assets) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record GithubAsset(String name, @JsonProperty("browser_download_url") String url, String digest) {
	}
}
