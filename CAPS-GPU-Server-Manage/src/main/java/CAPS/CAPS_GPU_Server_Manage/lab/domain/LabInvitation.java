package CAPS.CAPS_GPU_Server_Manage.lab.domain;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 연구실 초대. 책임자가 학번으로 초대하고, 초대받은 사람이 콘솔에서 수락하거나 거절한다.
 * 기한(expiresAt)이 지난 초대는 수락할 수 없고, 다시 초대하면 새 초대가 만들어진다.
 */
@Entity
@Table(name = "lab_invitation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LabInvitation {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "lab_id", nullable = false, updatable = false)
	private Lab lab;

	/** 초대받은 사람 */
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	/** 초대한 책임자. 그 계정이 삭제되면 null */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "invited_by", updatable = false)
	private User invitedBy;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private LabInvitationStatus status = LabInvitationStatus.PENDING;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	/** 수락, 거절, 취소하거나 기한이 지난 것으로 처리한 시각 */
	@Column(name = "decided_at")
	private Instant decidedAt;

	public static LabInvitation of(Lab lab, User user, User invitedBy, Instant now, Instant expiresAt) {
		LabInvitation invitation = new LabInvitation();
		invitation.lab = lab;
		invitation.user = user;
		invitation.invitedBy = invitedBy;
		invitation.createdAt = now;
		invitation.expiresAt = expiresAt;
		return invitation;
	}

	/** 지금 수락하거나 거절할 수 있는 초대인지(대기 중이고 기한이 남음) */
	public boolean isOpenAt(Instant now) {
		return status == LabInvitationStatus.PENDING && expiresAt.isAfter(now);
	}

	public void close(LabInvitationStatus status, Instant now) {
		this.status = status;
		this.decidedAt = now;
	}
}
