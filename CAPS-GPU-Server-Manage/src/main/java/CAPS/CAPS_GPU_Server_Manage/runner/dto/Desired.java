package CAPS.CAPS_GPU_Server_Manage.runner.dto;

/** Runner가 맞춰야 할 인스턴스의 상태(API 명세서 8.2의 desired). 종료 중이거나 끝난 인스턴스는 STOPPED, 그 밖의 활성 인스턴스는 RUNNING이다. */
public enum Desired {

	/** 떠 있어야 한다 */
	RUNNING,
	/** 꺼져 있어야 한다 */
	STOPPED
}
