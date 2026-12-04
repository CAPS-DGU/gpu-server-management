package CAPS.CAPS_GPU_Server_Manage.user.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import org.hibernate.annotations.DynamicUpdate;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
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
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 사용자 계정. user는 PostgreSQL 예약어라 테이블 이름은 users다.
 * 수정할 때는 바뀐 컬럼만 갱신한다(@DynamicUpdate). 한 계정의 서로 다른 컬럼을 수정하는 요청이 겹쳐도 서로의 결과를 덮어쓰지 않는다.
 * 예: 로그인 시각을 기록하는 사이에 관리자가 바꾼 상태가 이전 값으로 되돌아가지 않는다.
 */
@Entity
@Table(name = "users")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 학번. 로그인 ID이고, 인스턴스의 접속 이름(학번 또는 학번-인스턴스 이름)에도 사용한다 */
	@Column(name = "student_no", nullable = false, unique = true, length = 20)
	private String studentNo;

	@Column(name = "password_hash", nullable = false, length = 100)
	private String passwordHash;

	@Column(nullable = false, length = 50)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Role role;

	/** 소속 연구실. 가입할 때는 비어 있고 관리자가 지정한다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "lab_id")
	private Lab lab;

	/** 연구실 책임자. 구성원을 초대하고 제외하며 구성원의 주간 한도를 정한다. 소속이 바뀌면 해제된다 */
	@Column(name = "lab_head", nullable = false)
	private boolean labHead;

	/** 책임자가 정한, 연구실 크레딧에서 한 주에 쓸 수 있는 한도. null이면 제한 없음 */
	@Column(name = "lab_weekly_limit", precision = 12, scale = 2)
	private java.math.BigDecimal labWeeklyLimit;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private UserStatus status;

	/** 관리자가 비밀번호를 초기화하면 true. 변경하기 전에는 내 정보 조회와 비밀번호 변경만 할 수 있다 */
	@Column(name = "must_change_password", nullable = false)
	private boolean mustChangePassword;

	/**
	 * 정산된 크레딧 잔액. 관리자의 부여와 조정, 끝난 인스턴스의 사용분만 반영된다.
	 * 과금 중인 인스턴스의 사용분까지 뺀 값은 추정 잔액이라 하고 CreditMath가 계산한다
	 */
	@Column(name = "credit_balance", nullable = false, precision = 12, scale = 2)
	private BigDecimal creditBalance;

	@Column(name = "notifications_read_at")
	private Instant notificationsReadAt;

	@Column(name = "last_login_at")
	private Instant lastLoginAt;

	/** 승인한 시각과 관리자(명단으로 자동 승인했으면 null), 명단으로 승인했으면 그 명단의 이름 */
	@Column(name = "approved_at")
	private Instant approvedAt;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "approved_by")
	private User approvedBy;

	@Column(name = "approved_via", length = 100)
	private String approvedVia;

	/** 가입할 때 동의한 개인정보 수집·이용 안내의 판과 시각 */
	@Column(name = "consent_version", length = 20)
	private String consentVersion;

	@Column(name = "consent_at")
	private Instant consentAt;

	/** 2단계 로그인(TOTP) 비밀 값(암호화)과 켠 시각. 꺼져 있으면 둘 다 null */
	@Column(name = "totp_secret")
	private String totpSecret;

	@Column(name = "totp_enabled_at")
	private Instant totpEnabledAt;

	/** 휴면으로 바뀐 시각과 사유(예: 2026 전기 졸업). 휴면이 아니면 null */
	@Column(name = "dormant_since")
	private Instant dormantSince;

	@Column(name = "dormant_reason", length = 100)
	private String dormantReason;

	/** 관리자가 만든 계정의 초기 비밀번호를 쓸 수 있는 마지막 시각. 비밀번호를 바꾸면 null */
	@Column(name = "initial_password_expires_at")
	private Instant initialPasswordExpiresAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 가입 신청으로 생성되는 계정. 승인 대기, 수강생, 소속 없음, 크레딧 0으로 시작한다. */
	public static User pending(String studentNo, String name, String passwordHash) {
		User user = new User();
		user.studentNo = studentNo;
		user.name = name;
		user.passwordHash = passwordHash;
		user.role = Role.STUDENT;
		user.status = UserStatus.PENDING;
		user.mustChangePassword = false;
		user.creditBalance = BigDecimal.ZERO;
		return user;
	}

	public boolean isPending() {
		return status == UserStatus.PENDING;
	}

	/** 관리자 API를 사용할 수 있는 계정인지 */
	public boolean isActiveAdmin() {
		return role == Role.ADMIN && status == UserStatus.ACTIVE;
	}

	/** 승인 기록. admin은 승인한 관리자, via는 명단으로 승인했을 때 명단의 이름이다 */
	public void recordApproval(User admin, String via, Instant now) {
		this.approvedBy = admin;
		this.approvedVia = via;
		this.approvedAt = now;
	}

	public boolean isTwoFactorEnabled() {
		return totpEnabledAt != null;
	}

	public void enableTwoFactor(String sealedSecret, Instant now) {
		this.totpSecret = sealedSecret;
		this.totpEnabledAt = now;
	}

	public void disableTwoFactor() {
		this.totpSecret = null;
		this.totpEnabledAt = null;
	}

	public void recordConsent(String version, Instant now) {
		this.consentVersion = version;
		this.consentAt = now;
	}

	/** 가입 신청을 승인한다. 역할과 소속은 승인하면서 함께 지정할 수 있다. */
	public void approve(Role role, Lab lab) {
		this.status = UserStatus.ACTIVE;
		this.role = role;
		changeLab(lab);
	}

	public void changeRole(Role role) {
		this.role = role;
	}

	/** 소속을 바꾼다. null이면 소속 없음 */
	public void changeLab(Lab lab) {
		boolean same = this.lab != null && lab != null && this.lab.getId().equals(lab.getId());
		this.lab = lab;
		if (!same) {
			// 책임자 지정과 주간 한도는 연구실 안에서의 것이라 소속이 바뀌면 없어진다
			this.labHead = false;
			this.labWeeklyLimit = null;
		}
	}

	/** 연구실 책임자로 지정하거나 해제한다. 소속이 있어야 한다 */
	public void appointLabHead(boolean head) {
		this.labHead = head && this.lab != null;
	}

	/** 연구실 크레딧의 주간 한도. null이면 제한 없음 */
	public void changeLabWeeklyLimit(java.math.BigDecimal limit) {
		this.labWeeklyLimit = limit == null ? null : limit.setScale(2, java.math.RoundingMode.HALF_UP);
	}

	public void rename(String name) {
		this.name = name;
	}

	/**
	 * 관리자가 명단으로 만든 계정. 바로 쓸 수 있고(ACTIVE), 첫 로그인에서 비밀번호를 바꿔야 한다.
	 * 초기 비밀번호는 initialPasswordExpiresAt까지만 쓸 수 있다(학번만 알면 남의 계정에 먼저 들어갈 수 있으므로).
	 */
	public static User created(String studentNo, String name, String passwordHash, Role role, Instant initialPasswordExpiresAt) {
		User user = pending(studentNo, name, passwordHash);
		user.role = role;
		user.status = UserStatus.ACTIVE;
		user.mustChangePassword = true;
		user.initialPasswordExpiresAt = initialPasswordExpiresAt;
		return user;
	}

	public boolean isDormant() {
		return status == UserStatus.DORMANT;
	}

	/** 휴면으로 바꾼다(졸업, 휴학 등). 실행 중인 인스턴스 중지와 로그인 세션 삭제는 호출하는 쪽이 한다 */
	public void makeDormant(String reason, Instant now) {
		this.status = UserStatus.DORMANT;
		this.dormantSince = now;
		this.dormantReason = reason;
	}

	/** 휴면이나 비활성 계정을 다시 쓸 수 있게 한다 */
	public void activate() {
		this.status = UserStatus.ACTIVE;
		this.dormantSince = null;
		this.dormantReason = null;
	}

	/** 초기 비밀번호를 쓸 수 있는 기간이 지났는가(비밀번호를 아직 바꾸지 않은 계정만) */
	public boolean initialPasswordExpiredAt(Instant now) {
		return mustChangePassword && initialPasswordExpiresAt != null && now.isAfter(initialPasswordExpiresAt);
	}

	/** 관리자가 초기 비밀번호를 다시 정했다(재발급) */
	public void reissueInitialPassword(String passwordHash, Instant expiresAt) {
		this.passwordHash = passwordHash;
		this.mustChangePassword = true;
		this.initialPasswordExpiresAt = expiresAt;
	}

	/** 계정을 비활성화한다(DISABLED). 다시 쓰게 하려면 activate, 휴면은 makeDormant, 승인은 approve로 한다. */
	public void changeStatus(UserStatus status) {
		if (status == UserStatus.ACTIVE) {
			activate();
		} else {
			this.status = status;
		}
	}

	/** 비밀번호를 바꾸면 변경 강제도 해제된다. */
	public void changePassword(String newPasswordHash) {
		this.passwordHash = newPasswordHash;
		this.mustChangePassword = false;
		this.initialPasswordExpiresAt = null;
	}

	/** 관리자가 임시 비밀번호로 바꾼다. 다음 로그인 때 본인이 새 비밀번호로 변경해야 한다. */
	public void resetPassword(String temporaryPasswordHash) {
		this.passwordHash = temporaryPasswordHash;
		this.mustChangePassword = true;
	}

	public void recordLogin(Instant now) {
		this.lastLoginAt = now;
	}

	/** 지금까지의 알림을 모두 읽음으로 처리한다. 이 시각보다 뒤에 생긴 알림만 읽지 않은 알림이다. */
	public void markNotificationsRead(Instant now) {
		this.notificationsReadAt = now;
	}

	/**
	 * 정산된 잔액에 amount를 더한다. 음수면 줄어든다. 크레딧 원장에 항목을 기록하는 것과 같은 트랜잭션에서, 이 계정의 행을 잠근 뒤에만 호출한다.
	 * 바뀐 컬럼만 갱신하므로(@DynamicUpdate) 그사이 다른 요청이 수정한 역할, 상태, 로그인 시각을 덮어쓰지 않는다.
	 * 잔액은 0 아래로 내려가지 않는다. 호출하는 쪽(조정, 정산)이 남은 잔액까지만 차감하고, 그렇지 않은 호출은 여기서 막는다.
	 */
	public void addCredit(BigDecimal amount) {
		BigDecimal after = this.creditBalance.add(amount);
		if (after.signum() < 0) {
			throw new IllegalStateException("크레딧 잔액은 0 아래로 내려갈 수 없다");
		}
		this.creditBalance = after;
	}

	@PrePersist
	void onCreate() {
		Instant now = Instant.now();
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	void onUpdate() {
		updatedAt = Instant.now();
	}
}
