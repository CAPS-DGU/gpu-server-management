package CAPS.CAPS_GPU_Server_Manage.lab.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 연구실. 장비를 제공하는 주체이자 사용자의 소속이다. */
@Entity
@Table(name = "lab")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Lab {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 50)
	private String name;

	/** 연구실의 주 크레딧. 구성원이 함께 쓰고 매주 월요일 0시(서울)에 다시 채워진다. 0이면 연구실 크레딧이 없다 */
	@Column(name = "weekly_credits", nullable = false, precision = 12, scale = 2)
	private java.math.BigDecimal weeklyCredits = java.math.BigDecimal.ZERO.setScale(2);

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	public static Lab of(String name) {
		Lab lab = new Lab();
		lab.name = name;
		return lab;
	}

	public void rename(String name) {
		this.name = name;
	}

	public void changeWeeklyCredits(java.math.BigDecimal weeklyCredits) {
		this.weeklyCredits = weeklyCredits.setScale(2, java.math.RoundingMode.HALF_UP);
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
