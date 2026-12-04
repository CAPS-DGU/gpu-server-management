package CAPS.CAPS_GPU_Server_Manage.node.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 장비 자동 업데이트의 상태. 값이 없으면(null) 평소 상태다 */
@Schema(enumAsRef = true, description = """
		장비 자동 업데이트의 상태. 값이 없으면 평소 상태다.

		- `UPDATING`: 업데이트 중. 새 인스턴스를 배치하지 않는다
		- `FAILED`: 업데이트 뒤의 점검에 실패함. 관리자가 확인하고 해제할 때까지 새 인스턴스를 배치하지 않는다""")
public enum NodeUpdateState {
	UPDATING,
	FAILED
}
