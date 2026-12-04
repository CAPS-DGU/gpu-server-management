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
		`lab`은 소속이 없으면, `lastLoginAt`은 로그인한 적이 없으면 `null`이다.
		`approval`은 승인 기록이다(이 기능 전에 승인된 계정은 `null`). 명단 일괄 처리로 만든 계정은 `via`에 명단의 이름이 있다.
		`twoFactorEnabled`는 2단계 로그인을 켰는지다. `dormantSince`와 `dormantReason`은 휴면 계정에만 있다.
		`initialPasswordExpiresAt`은 관리자가 준 초기 비밀번호를 아직 바꾸지 않은 계정에서 그 비밀번호를 쓸 수 있는 마지막 시각이다.""")
public record AdminUserResponse(Long id, String studentNo, String name, Role role, LabRef lab, UserStatus status,
		BigDecimal creditBalance, int activeInstances, Instant lastLoginAt, Instant createdAt, Approval approval,
		boolean twoFactorEnabled, Instant dormantSince, String dormantReason,
		Instant initialPasswordExpiresAt, boolean labHead, BigDecimal labWeeklyLimit) {

	/** 승인 기록 */
	public record Approval(Instant at, String by, String via) {

		static Approval of(User user) {
			if (user.getApprovedAt() == null) {
				return null;
			}
			return new Approval(user.getApprovedAt(), user.getApprovedBy() == null ? null : user.getApprovedBy().getName(),
					user.getApprovedVia());
		}
	}

	public static AdminUserResponse of(User user, int activeInstances) {
		return new AdminUserResponse(user.getId(), user.getStudentNo(), user.getName(), user.getRole(),
				LabRef.from(user.getLab()), user.getStatus(), user.getCreditBalance(), activeInstances,
				user.getLastLoginAt(), user.getCreatedAt(), Approval.of(user), user.isTwoFactorEnabled(),
				user.getDormantSince(), user.getDormantReason(),
				user.isMustChangePassword() ? user.getInitialPasswordExpiresAt() : null, user.isLabHead(),
				user.getLabWeeklyLimit());
	}
}
