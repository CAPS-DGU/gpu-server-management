package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;

/** 가입 승인 요청. 둘 다 선택이며, 비우면 수강생·소속 없음 그대로 승인된다. */
public record ApproveUserRequest(Role role, Long labId) {
}
