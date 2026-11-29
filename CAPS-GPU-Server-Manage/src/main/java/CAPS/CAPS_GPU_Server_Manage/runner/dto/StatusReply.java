package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		상태 보고의 응답. `status`는 보고를 반영한 뒤의 상태, `desired`는 Runner가 맞춰야 할 상태다.
		`computeLimitPct`는 배치 보고(`PROVISIONING`)의 응답에만 포함하는 연산 상한이다. Runner는 값이 1~99이면 컨테이너에 적용하고, 없거나 100이면 적용하지 않는다.""")
public record StatusReply(Long instanceId, InstanceStatus status, Desired desired,
		@JsonInclude(JsonInclude.Include.NON_NULL) Integer computeLimitPct) {
}
