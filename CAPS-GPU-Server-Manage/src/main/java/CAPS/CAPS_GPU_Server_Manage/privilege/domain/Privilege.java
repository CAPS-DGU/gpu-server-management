package CAPS.CAPS_GPU_Server_Manage.privilege.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 혜택: 관리자가 명단으로 정한 사람들에게 매달 주는 크레딧(예: 2027-1 머신러닝 실습, ○○연구실 연구과제).
 * 무엇 때문인지는 이름이 말하고 시스템은 해석하지 않는다. endsOn(서울 날짜, 그날까지)이 지나거나 삭제하면 끝난다.
 */
@Entity
@Table(name = "privilege")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Privilege {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 100)
	private String name;

	@Column(name = "monthly_credits", nullable = false, precision = 12, scale = 2)
	private BigDecimal monthlyCredits;

	@Column(name = "ends_on")
	private LocalDate endsOn;

	@Column(length = 500)
	private String note;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "created_by")
	private User createdBy;

	@ManyToMany
	@JoinTable(name = "privilege_member", joinColumns = @JoinColumn(name = "privilege_id"),
			inverseJoinColumns = @JoinColumn(name = "user_id"))
	private Set<User> members = new LinkedHashSet<>();

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public static Privilege create(String name, BigDecimal monthlyCredits, LocalDate endsOn, String note, User createdBy) {
		Privilege p = new Privilege();
		p.change(name, monthlyCredits, endsOn, note);
		p.createdBy = createdBy;
		return p;
	}

	public void change(String name, BigDecimal monthlyCredits, LocalDate endsOn, String note) {
		this.name = name;
		this.monthlyCredits = monthlyCredits;
		this.endsOn = endsOn;
		this.note = note;
	}

	/** today(서울 날짜)에 쓸 수 있는지: 끝나는 날 당일까지 */
	public boolean activeOn(LocalDate today) {
		return endsOn == null || !today.isAfter(endsOn);
	}

	/** 사람을 더한다. 이미 있으면 false */
	public boolean add(User user) {
		return members.add(user);
	}

	public boolean remove(User user) {
		return members.remove(user);
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
		updatedAt = createdAt;
	}

	@PreUpdate
	void onUpdate() {
		updatedAt = Instant.now();
	}
}
