package CAPS.CAPS_GPU_Server_Manage.notebook.dto;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		브라우저에서 JupyterLab을 여는 주소. `url`에는 일회용 입장권(`ticket`)이 붙어 있으며 `expiresAt`까지 한 번만 쓸 수 있다.
		새 탭에서 이 주소를 열면 노트북 호스트가 이 인스턴스 경로에만 유효한 쿠키를 주고 JupyterLab으로 보낸다.""")
public record NotebookLink(String url, Instant expiresAt) {
}
