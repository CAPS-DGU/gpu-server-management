package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import java.util.Arrays;
import java.util.List;

/**
 * 인스턴스의 상태(ERD 4.3). 활성 상태의 인스턴스만 자리를 차지하고 동시 인스턴스 상한 계산에 포함된다.
 * 어느 상태에서 어느 상태로 전이할 수 있는지는 InstanceTransition에 정의되어 있다.
 */
public enum InstanceStatus {

	/** 요청 접수. Runner의 판정을 기다린다 */
	REQUESTED(true),
	/** 배치할 카드가 정해졌고 컨테이너를 시작하는 중이다 */
	PROVISIONING(true),
	/** 실행 중. 접속할 수 있다 */
	RUNNING(true),
	/** 종료 요청됨. Runner가 컨테이너를 종료하기를 기다린다 */
	STOPPING(true),
	/** 종료됨 */
	STOPPED(false),
	/** 거절됨. 자리가 없었다 */
	REJECTED(false),
	/** 시작 실패 */
	FAILED(false),
	/** 상실됨. 장비가 사라졌다 */
	LOST(false);

	/** 활성 상태 네 가지. 쿼리 조건으로 사용한다 */
	public static final List<InstanceStatus> ACTIVE = Arrays.stream(values()).filter(InstanceStatus::isActive).toList();

	private final boolean active;

	InstanceStatus(boolean active) {
		this.active = active;
	}

	public boolean isActive() {
		return active;
	}
}
