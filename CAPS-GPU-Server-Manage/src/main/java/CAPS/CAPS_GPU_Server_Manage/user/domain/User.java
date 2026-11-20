package CAPS.CAPS_GPU_Server_Manage.user.domain;

import java.math.BigDecimal;
import java.time.Instant;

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
 * 수정할 때는 바뀐 칸만 쓴다(@DynamicUpdate). 한 계정의 다른 칸을 고치는 요청이 겹쳐도 서로의 결과를 덮어쓰지 않는다.
 * 예: 로그인 시각을 적는 사이에 관리자가 바꾼 상태가 예전 값으로 되돌아가지 않는다.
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

	/** 학번. 로그인 ID이자 SSH 사용자 이름의 앞부분 */
	@Column(name = "student_no", nullable = false, unique = true, length = 20)
	private String studentNo;

	@Column(name = "password_hash", nullable = false, length = 100)
	private String passwordHash;

	@Column(nullable = false, length = 50)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Role role;

	/** 소속 연구실. 가입할 때는 비어 있고 관리자가 정한다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "lab_id")
	private Lab lab;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private UserStatus status;

	/** 관리자가 비밀번호를 초기화하면 true. 바꾸기 전에는 다른 API를 쓸 수 없다 */
	@Column(name = "must_change_password", nullable = false)
	private boolean mustChangePassword;

	@Column(name = "credit_balance", nullable = false, precision = 12, scale = 2)
	private BigDecimal creditBalance;

	@Column(name = "notifications_read_at")
	private Instant notificationsReadAt;

	@Column(name = "last_login_at")
	private Instant lastLoginAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** 회원 가입으로 생기는 계정. 승인 대기, 수강생, 소속 없음, 크레딧 0에서 시작한다. */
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

	/** 관리자 API를 쓸 수 있는 계정인지 */
	public boolean isActiveAdmin() {
		return role == Role.ADMIN && status == UserStatus.ACTIVE;
	}

	/** 가입 신청을 승인한다. 역할과 소속은 승인하면서 함께 정할 수 있다. */
	public void approve(Role role, Lab lab) {
		this.status = UserStatus.ACTIVE;
		this.role = role;
		this.lab = lab;
	}

	public void changeRole(Role role) {
		this.role = role;
	}

	/** 소속을 바꾼다. null이면 소속 없음 */
	public void changeLab(Lab lab) {
		this.lab = lab;
	}

	public void rename(String name) {
		this.name = name;
	}

	/** 계정을 끄거나(DISABLED) 다시 켠다(ACTIVE). 승인은 approve로 한다. */
	public void changeStatus(UserStatus status) {
		this.status = status;
	}

	/** 비밀번호를 바꾸면 변경 강제도 풀린다. */
	public void changePassword(String newPasswordHash) {
		this.passwordHash = newPasswordHash;
		this.mustChangePassword = false;
	}

	/** 관리자가 임시 비밀번호로 바꾼다. 다음 로그인 때 본인이 새로 정해야 한다. */
	public void resetPassword(String temporaryPasswordHash) {
		this.passwordHash = temporaryPasswordHash;
		this.mustChangePassword = true;
	}

	public void recordLogin(Instant now) {
		this.lastLoginAt = now;
	}

	/** 지금까지의 알림을 모두 읽은 것으로 한다. 이 시각보다 뒤에 생긴 알림만 읽지 않은 알림이다. */
	public void markNotificationsRead(Instant now) {
		this.notificationsReadAt = now;
	}

	/**
	 * 정산된 잔액에 그만큼을 더한다. 음수면 줄어든다. 크레딧 원장에 한 줄을 적는 것과 같은 트랜잭션에서, 이 계정의 행을 잠근 뒤에만 부른다.
	 * 바뀐 칸만 쓰므로(@DynamicUpdate) 그사이 다른 요청이 고친 역할·상태·로그인 시각을 건드리지 않는다.
	 */
	public void addCredit(BigDecimal amount) {
		this.creditBalance = this.creditBalance.add(amount);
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
