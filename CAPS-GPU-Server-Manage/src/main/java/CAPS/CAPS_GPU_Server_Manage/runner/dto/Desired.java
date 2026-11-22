package CAPS.CAPS_GPU_Server_Manage.runner.dto;

/** Runner가 맞춰야 할 인스턴스의 상태(API 명세서 8.2의 desired). 종료 중이거나 종료된 인스턴스는 STOPPED, 그 밖의 활성 인스턴스는 RUNNING이다. */
public enum Desired {

	/** 실행 중이어야 한다 */
	RUNNING,
	/** 종료되어 있어야 한다 */
	STOPPED
}
