package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;

/**
 * 상태 보고의 응답(API 명세서 8.3). 보고를 반영한 뒤의 상태와 Runner가 맞춰야 할 상태다.
 * computeLimitPct는 배치 보고(PROVISIONING)의 응답에만 담기는 인스턴스의 연산 상한이다.
 * Runner는 값이 1 ~ 99면 컨테이너에 적용하고, 없거나(연산 제한을 끈 티어) 100이면 적용하지 않는다.
 */
public record StatusReply(Long instanceId, InstanceStatus status, Desired desired,
		@JsonInclude(JsonInclude.Include.NON_NULL) Integer computeLimitPct) {
}
