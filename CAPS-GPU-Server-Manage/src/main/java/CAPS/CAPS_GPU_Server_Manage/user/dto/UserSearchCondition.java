package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;

/** GET /admin/users 의 검색 조건. 비운 조건은 적용하지 않는다. q는 학번이나 이름에 포함된 문자열이다. */
public record UserSearchCondition(String q, Role role, Long labId, UserStatus status) {
}
