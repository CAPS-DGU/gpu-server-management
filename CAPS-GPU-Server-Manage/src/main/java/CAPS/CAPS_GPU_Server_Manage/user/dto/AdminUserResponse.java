package CAPS.CAPS_GPU_Server_Manage.user.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 사용자 응답. `creditBalance`는 정산된 크레딧 잔액, `activeInstances`는 활성 인스턴스 수다.
		`lab`은 소속이 없으면, `lastLoginAt`은 로그인한 적이 없으면 `null`이다.""")
public record AdminUserResponse(Long id, String studentNo, String name, Role role, LabRef lab, UserStatus status,
		BigDecimal creditBalance, int activeInstances, Instant lastLoginAt, Instant createdAt) {

	public static AdminUserResponse of(User user, int activeInstances) {
		return new AdminUserResponse(user.getId(), user.getStudentNo(), user.getName(), user.getRole(),
				LabRef.from(user.getLab()), user.getStatus(), user.getCreditBalance(), activeInstances,
				user.getLastLoginAt(), user.getCreatedAt());
	}
}
