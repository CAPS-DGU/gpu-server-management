package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		상태 보고의 응답. `status`는 보고를 반영한 뒤의 상태, `desired`는 Runner가 맞춰야 할 상태다.
		`computeLimitPct`, `vramLimitMib`, `tunnelPort`는 배치 보고(`PROVISIONING`)의 응답에만 포함한다.
		`computeLimitPct`는 연산 상한이며 Runner는 값이 1~99이면 컨테이너에 적용하고, 없거나 100이면 적용하지 않는다.
		`vramLimitMib`는 컨테이너에 걸 GPU 메모리 제한값(가용 크기 + 카드 모델의 손실), `tunnelPort`는 역방향 터널을 열 EC2 루프백 포트다.
		`notebookTunnelPort`는 JupyterLab의 역방향 터널 포트이며, 노트북을 켠 인스턴스이고 노트북 기능을 설정한 서버일 때만 있다.""")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StatusReply(Long instanceId, InstanceStatus status, Desired desired, Integer computeLimitPct,
		Integer vramLimitMib, Integer tunnelPort, Integer notebookTunnelPort) {

	public StatusReply(Long instanceId, InstanceStatus status, Desired desired) {
		this(instanceId, status, desired, null, null, null, null);
	}
}
