package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		동기화 응답의 활성 인스턴스. `desired`는 Runner가 맞춰야 할 상태다.
		`spec`은 생성 시점의 사양이라 바뀌지 않고, `tools`와 `sshPublicKeys`는 실행 중에도 바뀔 수 있다.
		`stopReason`은 종료 중인 인스턴스에만 있으며(`USER_STOP`, `ADMIN_STOP`), Runner는 `STOPPED` 보고의 `endReason`으로 이 값을 그대로 보낸다.
		값이 없는 필드는 응답에 포함하지 않는다.""")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SyncInstance(Long instanceId, InstanceStatus status, Desired desired, SyncSpec spec, Tools tools,
		List<String> sshPublicKeys, EndReason stopReason) {

	/** 웹 도구 스위치 */
	public record Tools(boolean jupyter, boolean tensorboard) {
	}
}
