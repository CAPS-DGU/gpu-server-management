package CAPS.CAPS_GPU_Server_Manage.outage.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 보고 끊김의 원인. 다시 연결될 때 runner 시작 시각, 서버 부팅 시각, 백엔드 시작 시각을 비교해 정한다 */
@Schema(enumAsRef = true, description = """
		보고 끊김의 원인(추정).

		- `NETWORK`: 서버와 runner는 계속 실행 중이었고 연결만 끊겼다
		- `RUNNER_RESTART`: runner 프로그램이 다시 시작됐다
		- `REBOOT`: GPU 서버가 다시 시작됐다(꺼졌거나 재부팅)
		- `BACKEND_RESTART`: 백엔드가 멈춰 있었다(배포, 재시작). GPU 서버는 정상이었다
		- `UPDATE`: 장비가 자동 업데이트를 하느라 다시 시작했다(예정된 일)
		- `UNKNOWN`: 판단할 값이 없다(예전 runner)""")
public enum OutageCause {
	NETWORK,
	RUNNER_RESTART,
	REBOOT,
	BACKEND_RESTART,
	UPDATE,
	UNKNOWN;

	/** 사용자가 서버를 쓸 수 없었던 원인인지. 백엔드 재시작 중에도 SSH와 실행 중인 인스턴스는 그대로였다 */
	public boolean serverUnusable() {
		return this != BACKEND_RESTART;
	}
}
