package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;

/** 요청마다 인증 필터가 확인하는 계정의 현재 상태. 역할과 상태가 바뀌면 다음 요청부터 반영된다. */
public record AuthInfo(Long id, String studentNo, Role role, UserStatus status, boolean mustChangePassword,
		boolean twoFactorEnabled) {
}
