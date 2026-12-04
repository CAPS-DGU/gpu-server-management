package CAPS.CAPS_GPU_Server_Manage.user.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		내 정보. `lab`은 소속 연구실이며 없으면 `null`이다.
		`mustChangePassword`가 `true`이면 비밀번호를 변경하기 전에는 내 정보 조회와 비밀번호 변경만 호출할 수 있다.
		`sshKeyCount`는 쓸 수 있는 SSH 키 수(사용 기간이 끝난 키는 세지 않는다), `unreadNotifications`는 읽지 않은 알림 수다.
		`consentNeeded`가 `true`이면 개인정보 수집·이용에 아직 동의하지 않은 계정이다(관리자가 명단으로 만든 계정). 비밀번호를 바꿀 때 함께 동의한다.
		`initialPasswordExpiresAt`은 관리자가 준 초기 비밀번호를 쓸 수 있는 마지막 시각이며 없으면 `null`이다.""")
public record MeResponse(Long id, String studentNo, String name, Role role, LabRef lab, boolean mustChangePassword,
		int sshKeyCount, int unreadNotifications, Instant createdAt, boolean consentNeeded, Instant initialPasswordExpiresAt,
		boolean labHead) {

	public static MeResponse of(User user, int sshKeyCount, int unreadNotifications) {
		return new MeResponse(user.getId(), user.getStudentNo(), user.getName(), user.getRole(),
				LabRef.from(user.getLab()), user.isMustChangePassword(), sshKeyCount, unreadNotifications,
				user.getCreatedAt(), user.getConsentVersion() == null, user.getInitialPasswordExpiresAt(),
				user.isLabHead());
	}
}
