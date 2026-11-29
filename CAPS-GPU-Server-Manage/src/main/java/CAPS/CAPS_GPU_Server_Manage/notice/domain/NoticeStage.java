package CAPS.CAPS_GPU_Server_Manage.notice.domain;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = """
		공지의 지금 단계. `SCHEDULED`: 예정된 점검, `ONGOING`: 진행 중인 장애·점검이나 게시 중인 안내, `RESOLVED`: 해결된 장애""")
public enum NoticeStage {
	SCHEDULED, ONGOING, RESOLVED
}
