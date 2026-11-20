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

	/** 연구실끼리 겹치지 않는다 */
	@Column(nullable = false, unique = true, length = 50)
	private String name;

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

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
