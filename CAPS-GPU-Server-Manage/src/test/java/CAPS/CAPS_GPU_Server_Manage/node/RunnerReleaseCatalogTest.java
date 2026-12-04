package CAPS.CAPS_GPU_Server_Manage.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.dto.RunnerRelease;
import CAPS.CAPS_GPU_Server_Manage.node.service.RunnerReleaseCatalog;
import tools.jackson.databind.json.JsonMapper;

class RunnerReleaseCatalogTest {

	private static final String PREFIX = "https://github.com/CAPS-DGU/gpu-server-management/releases/download/";
	private static final String SHA = "7881415755d7a43f3be468bed6330074ef10e7d8fc7bc3dcd7e1f9a2f0471f7d";

	private HttpServer server;
	private final AtomicInteger calls = new AtomicInteger();
	private volatile int status = 200;

	@BeforeEach
	void start() throws Exception {
		String body = """
				[
				 {"tag_name": "v0.9.0", "published_at": "2026-12-05T01:00:00Z", "draft": true, "prerelease": false, "assets": []},
				 {"tag_name": "v0.8.1-rc.1", "published_at": "2026-12-04T05:00:00Z", "draft": false, "prerelease": true, "html_url": "x",
				  "assets": [{"name": "tfx-runner-v0.8.1-rc.1-linux-amd64.tar.gz", "digest": null,
				              "browser_download_url": "%1$sv0.8.1-rc.1/tfx-runner-v0.8.1-rc.1-linux-amd64.tar.gz"}]},
				 {"tag_name": "v0.8.0", "published_at": "2026-12-04T02:30:00Z", "draft": false, "prerelease": false,
				  "assets": [{"name": "tfx-runner-v0.8.0.sha256", "digest": "sha256:%2$s", "browser_download_url": "%1$sv0.8.0/tfx-runner-v0.8.0.sha256"},
				             {"name": "tfx-runner-v0.8.0-linux-amd64.tar.gz", "digest": "sha256:%2$s", "size": 3843834,
				              "browser_download_url": "%1$sv0.8.0/tfx-runner-v0.8.0-linux-amd64.tar.gz"}]},
				 {"tag_name": "v0.7.0", "published_at": "2026-12-01T02:30:00Z", "draft": false, "prerelease": false,
				  "assets": [{"name": "tfx-runner-v0.7.0-linux-amd64.tar.gz", "digest": "sha256:%2$s",
				              "browser_download_url": "https://example.invalid/v0.7.0/tfx-runner-v0.7.0-linux-amd64.tar.gz"}]},
				 {"tag_name": "hami-core-f01e9f23", "published_at": "2026-11-30T00:00:00Z", "draft": false, "prerelease": false, "assets": []}
				]""".formatted(PREFIX, SHA);
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/releases", exchange -> {
			calls.incrementAndGet();
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private RunnerReleaseCatalog catalog() {
		return new RunnerReleaseCatalog(JsonMapper.builder().build(),
				"http://127.0.0.1:" + server.getAddress().getPort() + "/releases", PREFIX);
	}

	@Test
	void 릴리스_목록에서_Runner_릴리스만_골라_설치_묶음과_체크섬을_붙인다() {
		RunnerReleaseCatalog catalog = catalog();
		List<RunnerRelease> releases = catalog.list();
		assertThat(releases).extracting(RunnerRelease::version).containsExactly("v0.8.1-rc.1", "v0.8.0", "v0.7.0");
		// 체크섬이 없는 릴리스와 다른 곳의 파일을 가리키는 릴리스는 승인할 수 없게 비워 둔다
		assertThat(releases.get(0).prerelease()).isTrue();
		assertThat(releases.get(0).sha256()).isNull();
		assertThat(releases.get(1).bundleUrl()).isEqualTo(PREFIX + "v0.8.0/tfx-runner-v0.8.0-linux-amd64.tar.gz");
		assertThat(releases.get(1).sha256()).isEqualTo(SHA);
		assertThat(releases.get(2).bundleUrl()).isNull();
		// 5분 안에는 다시 부르지 않는다
		catalog.list();
		assertThat(calls.get()).isEqualTo(1);
	}

	@Test
	void GitHub이_답하지_않으면_목록을_가져오지_못했다고_알린다() {
		status = 403;
		assertThatThrownBy(() -> catalog().list()).isInstanceOf(ApiException.class)
				.extracting(e -> ((ApiException) e).getErrorCode()).isEqualTo(ErrorCode.RELEASE_LIST_UNAVAILABLE);
	}
}
