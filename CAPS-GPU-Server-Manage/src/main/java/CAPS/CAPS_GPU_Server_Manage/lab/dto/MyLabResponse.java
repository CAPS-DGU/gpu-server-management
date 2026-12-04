package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.LabInvitation;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		내 연구실. 소속이 없으면 `lab`이 `null`이고 `received`(내가 받은 초대)만 의미가 있다.
		`head`는 내가 책임자인지, `heads`는 책임자들이다. `weeklyCredits`는 연구실의 주 크레딧(매주 월요일 0시에 다시 채워진다),
		`used`는 이번 주에 쓴 양(정산한 것과 실행 중인 것의 지금까지 사용분), `remaining`은 남은 양, `resetsOn`은 다시 채워지는 날(서울 날짜)이다.
		`burnRatePerHour`는 연구실 크레딧으로 실행 중인 인스턴스의 시간당 요율 합, `hoursLeft`는 남은 시간이다(요율 합이 0이면 `null`).
		`enforced`가 `true`이면 다 썼을 때 연구실 크레딧으로 실행 중인 인스턴스를 플랫폼이 중지한다.
		`myWeeklyLimit`은 책임자가 나에게 정한 주간 한도(`null`이면 제한 없음), `myUsed`는 내가 이번 주에 쓴 양, `myAvailable`은 내가 더 쓸 수 있는 양이다.
		`members`와 `invitations`(연구실이 보낸 대기 중인 초대)는 책임자에게만 채워지고, 책임자가 아니면 `null`이다.""")
public record MyLabResponse(LabRef lab, boolean head, List<Person> heads, BigDecimal weeklyCredits, BigDecimal used,
		BigDecimal remaining, LocalDate resetsOn, BigDecimal burnRatePerHour, BigDecimal hoursLeft, boolean enforced,
		BigDecimal myWeeklyLimit, BigDecimal myUsed, BigDecimal myAvailable, List<Member> members,
		List<Invitation> invitations, List<Received> received) {

	@Schema(name = "LabPerson", description = "연구실 사람의 요약 정보")
	public record Person(Long id, String name) {

		public static Person from(User user) {
			return user == null ? null : new Person(user.getId(), user.getName());
		}
	}

	@Schema(name = "LabMember", description = """
			연구실 구성원. `weeklyLimit`은 주간 한도(`null`이면 제한 없음), `used`는 이번 주에 연구실 크레딧에서 쓴 양,
			`running`은 연구실 크레딧으로 실행 중인 인스턴스의 수다.""")
	public record Member(Long id, String studentNo, String name, boolean head, BigDecimal weeklyLimit, BigDecimal used,
			int running) {
	}

	@Schema(name = "LabInvitation", description = "연구실이 보낸 대기 중인 초대. `invitedBy`는 초대한 책임자의 이름이다")
	public record Invitation(Long id, String studentNo, String name, String invitedBy, Instant createdAt,
			Instant expiresAt) {

		public static Invitation from(LabInvitation invitation) {
			return new Invitation(invitation.getId(), invitation.getUser().getStudentNo(), invitation.getUser().getName(),
					invitation.getInvitedBy() == null ? null : invitation.getInvitedBy().getName(),
					invitation.getCreatedAt(), invitation.getExpiresAt());
		}
	}

	@Schema(name = "LabInvitationReceived", description = "내가 받은 대기 중인 초대. `invitedBy`는 초대한 책임자의 이름이다")
	public record Received(Long id, LabRef lab, String invitedBy, Instant createdAt, Instant expiresAt) {

		public static Received from(LabInvitation invitation) {
			return new Received(invitation.getId(), LabRef.from(invitation.getLab()),
					invitation.getInvitedBy() == null ? null : invitation.getInvitedBy().getName(),
					invitation.getCreatedAt(), invitation.getExpiresAt());
		}
	}

	/** 소속이 없는 사용자: 받은 초대만 있다 */
	public static MyLabResponse none(List<Received> received) {
		return new MyLabResponse(null, false, List.of(), null, null, null, null, null, null, false, null, null, null, null,
				null, received);
	}
}
