package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		Runner가 맞춰야 할 인스턴스의 상태. 종료 중이거나 끝난 인스턴스는 `STOPPED`, 그 밖의 활성 인스턴스는 `RUNNING`이다.""")
public enum Desired {

	/** 실행 중이어야 한다 */
	RUNNING,
	/** 종료되어 있어야 한다 */
	STOPPED
}
