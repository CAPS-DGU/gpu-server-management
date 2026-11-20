package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;

/** GET /admin/users 의 거르는 조건. 비운 칸은 거르지 않는다. q는 학번이나 이름에 들어 있는 글자다. */
public record UserSearchCondition(String q, Role role, Long labId, UserStatus status) {
}
