package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		연결 보고의 응답. 보고를 반영한 뒤의 장비 상태다.
		`nodeToken`은 장비별 토큰이며, 장비에 아직 토큰이 없을 때(처음 연결했거나 관리자가 토큰을 초기화했을 때) 한 번만 포함한다.
		Runner는 이 값을 저장해 두고 연결 보고를 뺀 모든 Runner 연동 API에 사용한다. 백엔드는 원문을 저장하지 않으므로 다시 받을 수 없다.""")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ConnectReply(Long nodeId, NodeStatus status, String nodeToken) {
}
