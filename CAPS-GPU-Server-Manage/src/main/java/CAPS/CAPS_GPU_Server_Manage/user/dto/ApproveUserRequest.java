package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;

/** 가입 승인 요청. 둘 다 선택 항목이며, 비우면 수강생이고 소속 없는 상태 그대로 승인된다. */
public record ApproveUserRequest(Role role, Long labId) {
}
