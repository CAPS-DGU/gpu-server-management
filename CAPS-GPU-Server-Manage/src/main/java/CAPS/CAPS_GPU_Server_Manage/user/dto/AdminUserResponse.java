package CAPS.CAPS_GPU_Server_Manage.user.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;

/** 관리자 API의 사용자 표현(API 명세서 7.6) */
public record AdminUserResponse(Long id, String studentNo, String name, Role role, LabRef lab, UserStatus status,
		BigDecimal creditBalance, int activeInstances, Instant lastLoginAt, Instant createdAt) {

	public static AdminUserResponse of(User user, int activeInstances) {
		return new AdminUserResponse(user.getId(), user.getStudentNo(), user.getName(), user.getRole(),
				LabRef.from(user.getLab()), user.getStatus(), user.getCreditBalance(), activeInstances,
				user.getLastLoginAt(), user.getCreatedAt());
	}
}
