package CAPS.CAPS_GPU_Server_Manage.instance.domain;

/** 인스턴스의 종료 사유(ERD 4.4). 사유마다 그 사유로 끝나는 상태가 정해져 있다. */
public enum EndReason {

	/** 사용자가 종료 */
	USER_STOP(InstanceStatus.STOPPED),
	/** 관리자가 강제 종료. 사유는 end_message에 적는다 */
	ADMIN_STOP(InstanceStatus.STOPPED),
	/** 장비의 일반 RAM을 너무 써서 종료됨 */
	HOST_OOM(InstanceStatus.STOPPED),
	/** 바깥에서 종료시킴 */
	KILLED(InstanceStatus.STOPPED),
	/** 몫 밖의 GPU 메모리를 써서 종료됨 */
	VRAM_OVERUSE(InstanceStatus.STOPPED),
	/** 티어에 남은 자리가 없음 */
	NO_CAPACITY(InstanceStatus.REJECTED),
	/** 컨테이너·CUDA 초기화 실패 */
	INIT_FAILED(InstanceStatus.FAILED),
	/** Runner가 제한 시간 안에 요청을 가져가지 않음 */
	RUNNER_TIMEOUT(InstanceStatus.FAILED),
	/** 장비 재부팅·전원 차단·회수 */
	NODE_LOST(InstanceStatus.LOST);

	private final InstanceStatus endStatus;

	EndReason(InstanceStatus endStatus) {
		this.endStatus = endStatus;
	}

	/** 이 사유로 끝난 인스턴스의 상태 */
	public InstanceStatus endStatus() {
		return endStatus;
	}

	/** 종료를 요청하면서 적는 사유인지(사용자의 종료, 관리자의 강제 종료) */
	public boolean isStopRequest() {
		return this == USER_STOP || this == ADMIN_STOP;
	}
}
