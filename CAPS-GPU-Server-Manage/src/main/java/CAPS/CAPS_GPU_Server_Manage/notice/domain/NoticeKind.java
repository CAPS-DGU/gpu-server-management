package CAPS.CAPS_GPU_Server_Manage.notice.domain;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = """
		공지의 종류.
		- `INCIDENT`: 장애. 해결할 때까지 보이고, 해결한 뒤 12시간 동안 '해결됨'으로 남는다
		- `MAINTENANCE`: 점검. 시작 7일 전부터 끝날 때까지 보인다(끝 시각 필수)
		- `INFO`: 안내. 시작부터 끝 시각(없으면 내릴 때)까지 보인다""")
public enum NoticeKind {
	INCIDENT, MAINTENANCE, INFO
}
