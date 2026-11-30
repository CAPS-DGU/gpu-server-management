package CAPS.CAPS_GPU_Server_Manage.tier.domain;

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

/**
 * 그래픽카드 등급(예: Standard, Workstation). 관리자가 카드 모델을 등급으로 묶고, 크기마다 쓸 수 있는 등급을 정한다.
 * rank는 높을수록 좋은 카드다(정렬과 "작은 크기가 높은 등급에 있음" 경고에 쓴다).
 */
@Entity
@Table(name = "gpu_grade")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GpuGrade {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 50)
	private String name;

	@Column(nullable = false)
	private int rank;

	@Column(length = 200)
	private String note;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	public static GpuGrade of(String name, int rank, String note) {
		GpuGrade g = new GpuGrade();
		g.change(name, rank, note);
		return g;
	}

	public void change(String name, int rank, String note) {
		this.name = name;
		this.rank = rank;
		this.note = note;
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
