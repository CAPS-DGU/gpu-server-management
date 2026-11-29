package CAPS.CAPS_GPU_Server_Manage.roster.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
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
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 가입 명단. 명단에 있는 학번(과 성명)으로 가입하면 이 명단의 역할, 소속, 시작 크레딧으로 바로 승인한다.
 * validUntil이 지나면(그날까지 유효) 더는 자동 승인하지 않는다. 날짜는 서울 시간 기준이다.
 */
@Entity
@Table(name = "roster")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Roster {

	public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 100)
	private String name;

	@Column(length = 500)
	private String note;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Role role;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "lab_id")
	private Lab lab;

	@Column(name = "starting_credits", nullable = false, precision = 12, scale = 2)
	private BigDecimal startingCredits;

	@Column(name = "valid_until")
	private LocalDate validUntil;

	/** 이 명단으로 승인한 계정의 이용 기간이 끝나는 날. null이면 끝을 정하지 않는다 */
	@Column(name = "access_until")
	private LocalDate accessUntil;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "created_by")
	private User createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	public static Roster create(String name, String note, Role role, Lab lab, BigDecimal startingCredits, LocalDate validUntil,
			LocalDate accessUntil, User createdBy) {
		Roster roster = new Roster();
		roster.name = name;
		roster.note = note;
		roster.role = role;
		roster.lab = lab;
		roster.startingCredits = startingCredits;
		roster.validUntil = validUntil;
		roster.accessUntil = accessUntil;
		roster.createdBy = createdBy;
		return roster;
	}

	/** 이 시각에 자동 승인에 쓸 수 있는지(유효 기간의 마지막 날까지) */
	public boolean isValidAt(Instant now) {
		return validUntil == null || !now.atZone(ZONE).toLocalDate().isAfter(validUntil);
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
