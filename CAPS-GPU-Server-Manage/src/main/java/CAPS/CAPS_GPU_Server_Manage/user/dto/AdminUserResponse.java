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
		`approval`은 승인 기록이다(이 기능 전에 승인된 계정은 `null`). 명단으로 자동 승인했으면 `via`에 명단의 이름이 있고 `by`는 없다.
		`rosterHint`는 승인 대기 계정에만 있으며, 이 학번이 가입 명단에 있는데 자동 승인되지 않은 이유를 알려 준다
		(`MATCH`: 지금 승인할 수 있음, `NAME_MISMATCH`: 이름이 다름, `EXPIRED`: 명단 기간이 지남, `USED`: 그 항목을 이미 다른 계정이 씀).
		`twoFactorEnabled`는 2단계 로그인을 켰는지다. `dormantSince`와 `dormantReason`은 휴면 계정에만 있다.
		`initialPasswordExpiresAt`은 관리자가 준 초기 비밀번호를 아직 바꾸지 않은 계정에서 그 비밀번호를 쓸 수 있는 마지막 시각이다.""")
public record AdminUserResponse(Long id, String studentNo, String name, Role role, LabRef lab, UserStatus status,
		BigDecimal creditBalance, int activeInstances, Instant lastLoginAt, Instant createdAt, Approval approval,
		RosterHint rosterHint, boolean twoFactorEnabled, Instant dormantSince, String dormantReason,
		Instant initialPasswordExpiresAt) {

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

	/** 승인 대기 계정의 학번이 가입 명단에 있을 때 */
	public record RosterHint(String status, Long rosterId, String rosterName) {
	}

	public static AdminUserResponse of(User user, int activeInstances) {
		return of(user, activeInstances, null);
	}

	public static AdminUserResponse of(User user, int activeInstances, RosterHint rosterHint) {
		return new AdminUserResponse(user.getId(), user.getStudentNo(), user.getName(), user.getRole(),
				LabRef.from(user.getLab()), user.getStatus(), user.getCreditBalance(), activeInstances,
				user.getLastLoginAt(), user.getCreatedAt(), Approval.of(user), rosterHint, user.isTwoFactorEnabled(),
				user.getDormantSince(), user.getDormantReason(),
				user.isMustChangePassword() ? user.getInitialPasswordExpiresAt() : null);
	}
}
