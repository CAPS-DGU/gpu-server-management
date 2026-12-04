package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 인스턴스의 종료 사유. 사유마다 인스턴스가 어떤 상태로 끝나는지 정해져 있다. */
@Schema(enumAsRef = true, description = """
		인스턴스의 종료 사유.

		- `USER_STOP`: 사용자가 종료
		- `ADMIN_STOP`: 관리자가 강제 종료
		- `HOST_OOM`: 장비의 메모리(RAM)를 너무 많이 사용해 종료됨
		- `KILLED`: 플랫폼의 종료 요청 없이 컨테이너가 종료됨
		- `VRAM_OVERUSE`: GPU 메모리 사용량이 배정된 크기를 초과해 종료됨
		- `DISK_OVERUSE`: 시스템 영역(홈 밖에 설치하거나 기록한 파일)의 크기가 상한을 초과해 종료됨
		- `NO_CAPACITY`: 티어에 남은 자리가 없어 거절됨
		- `INIT_FAILED`: 컨테이너 또는 CUDA 초기화 실패
		- `RUNNER_TIMEOUT`: Runner가 제한 시간 안에 요청을 가져가지 않음
		- `NODE_LOST`: 장비 재부팅, 전원 차단, 회수
		- `TIME_LIMIT`: 선택지의 실행 시간 제한으로 저절로 종료됨
		- `AUTO_STOP`: 사용자가 인스턴스에 정한 자동 중지 시간이 지나 종료됨
		- `CREDIT_EXHAUSTED`: 크레딧을 다 써서 플랫폼이 중지함""")
public enum EndReason {

	/** 사용자가 종료 */
	USER_STOP(InstanceStatus.STOPPED),
	/** 관리자가 강제 종료. 사유는 end_message에 기록한다 */
	ADMIN_STOP(InstanceStatus.STOPPED),
	/** 장비의 일반 RAM을 너무 많이 사용해 종료됨 */
	HOST_OOM(InstanceStatus.STOPPED),
	/** 플랫폼의 종료 요청 없이 컨테이너가 종료됨 */
	KILLED(InstanceStatus.STOPPED),
	/** GPU 메모리 사용량이 배정된 크기를 초과해 종료됨 */
	VRAM_OVERUSE(InstanceStatus.STOPPED),
	/** 시스템 영역(sudo로 설치하거나 홈 밖에 기록한 파일)의 크기가 Runner의 상한을 초과해 종료됨 */
	DISK_OVERUSE(InstanceStatus.STOPPED),
	/** 티어에 남은 자리가 없음 */
	NO_CAPACITY(InstanceStatus.REJECTED),
	/** 컨테이너 또는 CUDA 초기화 실패 */
	INIT_FAILED(InstanceStatus.FAILED),
	/** Runner가 제한 시간 안에 요청을 가져가지 않음 */
	RUNNER_TIMEOUT(InstanceStatus.FAILED),
	/** 장비 재부팅, 전원 차단, 회수 */
	NODE_LOST(InstanceStatus.LOST),
	/** 선택지의 실행 시간 제한으로 플랫폼이 종료함 */
	TIME_LIMIT(InstanceStatus.STOPPED),
	/** 사용자가 인스턴스에 정한 자동 중지 시간이 지나 플랫폼이 종료함 */
	AUTO_STOP(InstanceStatus.STOPPED),
	/** 크레딧을 다 써서 플랫폼이 중지함(크레딧 강제가 켜져 있을 때) */
	CREDIT_EXHAUSTED(InstanceStatus.STOPPED),
	/** 연구실의 이번 주 크레딧을 다 써서 플랫폼이 중지함(연구실 크레딧으로 실행한 인스턴스) */
	LAB_CREDIT_EXHAUSTED(InstanceStatus.STOPPED),
	/** 연구실 책임자가 정한 이 구성원의 주간 한도에 닿아 플랫폼이 중지함 */
	LAB_LIMIT_REACHED(InstanceStatus.STOPPED),
	/** 연구실 구성원에서 빠진 뒤 예고한 시각이 되어 플랫폼이 중지함 */
	LAB_REMOVED(InstanceStatus.STOPPED);

	private final InstanceStatus endStatus;

	EndReason(InstanceStatus endStatus) {
		this.endStatus = endStatus;
	}

	/** 이 사유로 끝난 인스턴스의 상태 */
	public InstanceStatus endStatus() {
		return endStatus;
	}

	/** 종료를 요청할 때 기록하는 사유인지(사용자의 종료, 관리자의 강제 종료, 플랫폼의 중지) */
	public boolean isStopRequest() {
		return this == USER_STOP || this == ADMIN_STOP || this == TIME_LIMIT || this == AUTO_STOP || this == CREDIT_EXHAUSTED
				|| isLabStop();
	}

	/** 연구실 크레딧 때문에 플랫폼이 중지한 사유인지 */
	public boolean isLabStop() {
		return this == LAB_CREDIT_EXHAUSTED || this == LAB_LIMIT_REACHED || this == LAB_REMOVED;
	}

	/**
	 * 사유의 상세(end_message)를 소유자에게 보여 줄 수 있는 사유인지. 관리자가 입력한 강제 종료 사유와 백엔드가 기록한 시간 초과 안내만 보여 준다.
	 * 그 밖의 사유에서는 Runner가 보낸 메시지가 기록되는데, 내부 사정이 들어 있을 수 있어 관리자에게만 보여 준다.
	 */
	public boolean messageVisibleToOwner() {
		return this == ADMIN_STOP || this == RUNNER_TIMEOUT || this == TIME_LIMIT || this == AUTO_STOP || this == CREDIT_EXHAUSTED
				|| isLabStop();
	}
}
