package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import java.util.Arrays;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 인스턴스의 상태. 활성 상태의 인스턴스만 자리를 차지하고, 사용자와 장비의 동시 인스턴스 상한을 계산할 때 포함된다.
 * 어느 상태에서 어느 상태로 전이할 수 있는지는 InstanceTransition에 정의되어 있다.
 */
@Schema(enumAsRef = true, description = """
		인스턴스의 상태. 앞의 네 가지가 활성 상태이고 뒤의 네 가지가 끝난 상태다.

		- `REQUESTED`: 접수. Runner가 배치할 카드를 정하거나 거절하기를 기다린다
		- `PROVISIONING`: 준비 중. 배치할 카드가 정해졌고 컨테이너를 시작하고 있다
		- `RUNNING`: 실행 중. 접속할 수 있다
		- `STOPPING`: 종료 중. 종료가 요청됐고 컨테이너가 종료되기를 기다린다
		- `STOPPED`: 종료됨
		- `REJECTED`: 거절됨. 자리가 없었다
		- `FAILED`: 시작 실패
		- `LOST`: 상실됨. 장비가 재부팅되거나 꺼지거나 회수되어 인스턴스가 없어졌다""")
public enum InstanceStatus {

	/** 접수. Runner가 배치할 카드를 정하거나 거절하기를 기다린다 */
	REQUESTED(true),
	/** 준비 중. 배치할 카드가 정해졌고 컨테이너를 시작하고 있다 */
	PROVISIONING(true),
	/** 실행 중. 접속할 수 있다 */
	RUNNING(true),
	/** 종료 중. 종료가 요청됐고 Runner가 컨테이너를 종료하기를 기다린다 */
	STOPPING(true),
	/** 종료됨 */
	STOPPED(false),
	/** 거절됨. 자리가 없었다 */
	REJECTED(false),
	/** 시작 실패 */
	FAILED(false),
	/** 상실됨. 장비가 재부팅되거나 꺼지거나 회수되어 인스턴스가 없어졌다 */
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
