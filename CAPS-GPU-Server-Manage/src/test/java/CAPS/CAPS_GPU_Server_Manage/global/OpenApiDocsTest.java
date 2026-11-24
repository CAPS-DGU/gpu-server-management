package CAPS.CAPS_GPU_Server_Manage.global;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 저장소의 docs/openapi.yaml이 코드와 일치하는지 확인한다.
 * API를 변경했다면 아래 명령으로 파일을 다시 만들어 함께 커밋한다.
 * sh gradlew test --tests '*OpenApiDocsTest' -PupdateOpenApi
 */
class OpenApiDocsTest extends IntegrationTestSupport {

	/** 테스트의 작업 디렉터리는 CAPS-GPU-Server-Manage 폴더다 */
	private static final Path FILE = Path.of("..", "docs", "openapi.yaml");

	@Test
	@DisplayName("docs/openapi.yaml은 코드로 만든 OpenAPI 명세와 같다")
	void committedSpecIsUpToDate() throws Exception {
		String generated = mockMvc.perform(get("/v3/api-docs.yaml"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		if (Boolean.getBoolean("openapi.update")) {
			Files.writeString(FILE, generated);
			return;
		}
		assertThat(Files.readString(FILE))
				.as("API가 바뀌었다. sh gradlew test --tests '*OpenApiDocsTest' -PupdateOpenApi 로 docs/openapi.yaml을 다시 만든다")
				.isEqualTo(generated);
	}
}
