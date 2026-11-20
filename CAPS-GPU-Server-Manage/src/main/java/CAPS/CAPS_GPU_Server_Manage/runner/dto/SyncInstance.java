package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;

/**
 * 동기화 응답 안의 활성 인스턴스 하나. desired가 Runner가 맞춰야 할 상태다.
 * spec은 생성 시점의 사양이라 바뀌지 않고, tools와 sshPublicKeys는 실행 중에도 바뀔 수 있다.
 * stopReason은 종료 중인 인스턴스에만 있고(USER_STOP, ADMIN_STOP), Runner가 STOPPED 보고의 endReason으로 그대로 돌려준다.
 * 해당하지 않는 칸은 응답에서 뺀다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SyncInstance(Long instanceId, InstanceStatus status, Desired desired, SyncSpec spec, Tools tools,
		List<String> sshPublicKeys, EndReason stopReason) {

	/** 웹 도구 스위치 */
	public record Tools(boolean jupyter, boolean tensorboard) {
	}
}
