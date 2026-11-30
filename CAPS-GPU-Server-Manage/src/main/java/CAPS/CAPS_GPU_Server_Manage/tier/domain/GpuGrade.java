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
 * 인스턴스 티어(예: Mini, Entry, Pro). 연산 성능의 등급이며 사용자는 티어와 VRAM을 고른다(VRAM 선택지는 Tier).
 * 카드 모델은 이름 규칙(modelRules)으로 티어에 들어가고 관리자가 모델마다 바꿀 수 있다. rank는 높을수록 좋은 카드다(정렬 순서).
 * 테이블 이름(gpu_grade)은 이전 이름인 "등급"에서 왔다.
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

	/** 사용자에게 보이는 설명 */
	@Column(length = 300)
	private String note;

	/** GiB·시간당 요율. 선택지의 시간당 요율은 이 값 × VRAM(GiB) × 카드 수다 */
	@Column(name = "credit_per_gib_hour", nullable = false, precision = 8, scale = 3)
	private java.math.BigDecimal creditPerGibHour;

	/** 사용자에게 제공하는지. 끄면 생성 화면에서 흐리게 보이고 고를 수 없다 */
	@Column(nullable = false)
	private boolean offered;

	/** 카드 모델 이름 규칙: 쉼표로 나눈 이름 일부(대소문자 무시). 예: "RTX 30" */
	@Column(name = "model_rules", nullable = false, length = 500)
	private String modelRules;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	public static GpuGrade of(String name, int rank, String note, java.math.BigDecimal creditPerGibHour, boolean offered,
			String modelRules) {
		GpuGrade g = new GpuGrade();
		g.change(name, rank, note, creditPerGibHour, offered, modelRules);
		return g;
	}

	public void change(String name, int rank, String note, java.math.BigDecimal creditPerGibHour, boolean offered,
			String modelRules) {
		this.name = name;
		this.rank = rank;
		this.note = note;
		this.creditPerGibHour = creditPerGibHour;
		this.offered = offered;
		this.modelRules = normalizeRules(modelRules);
	}

	/** 규칙의 이름 일부들. 빈 항목은 뺀다 */
	public java.util.List<String> rules() {
		return java.util.Arrays.stream(modelRules.split(",")).map(String::strip).filter(part -> !part.isEmpty()).toList();
	}

	/** 카드 모델 이름이 규칙에 맞는지(이름 일부가 들어 있는지, 대소문자 무시) */
	public boolean matches(String modelName) {
		String upper = modelName.toUpperCase(java.util.Locale.ROOT);
		return rules().stream().anyMatch(part -> upper.contains(part.toUpperCase(java.util.Locale.ROOT)));
	}

	/** "RTX 30,  rtx 40 ," → "RTX 30, rtx 40" */
	static String normalizeRules(String rules) {
		if (rules == null) {
			return "";
		}
		return String.join(", ", java.util.Arrays.stream(rules.split(",")).map(String::strip)
				.filter(part -> !part.isEmpty()).distinct().toList());
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
