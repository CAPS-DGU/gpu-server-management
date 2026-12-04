package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * VRAM 선택지. 사용자가 인스턴스를 만들 때 인스턴스 티어(GpuGrade)와 함께 고르는 상품이다(예: Entry 6 GB, Pro 2 × 48 GB).
 * SLICE는 카드를 나눠 쓰고(가용 크기 = vramGib GiB), WHOLE은 카드를 cardCount장 통째로 쓴다(카드에 적힌 메모리가 vramGib 이상).
 * 같은 티어의 카드에 빈 메모리가 있으면 배치한다(PlacementService). 클래스와 테이블 이름(tier)은 이전 이름에서 왔다.
 * 종류, VRAM, 카드 수는 만든 뒤에 바꾸지 않는다(바꾸려면 새 선택지를 만들고 이전 것을 끈다). 이전 크기(grade가 없는 행)는 꺼져 있다.
 */
@Entity
@Table(name = "tier")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Tier {

	/** 가용 크기의 상한(MiB). 1TiB다. 손실과 여유분을 더해도 int 범위를 넘지 않게 하는 값이고, 실제 카드보다 훨씬 크다 */
	public static final long MAX_USABLE_MIB = 1_048_576;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 상품명. 선택지는 "티어 VRAM"(예: Entry 6 GB)으로 정해지고 티어 이름을 바꾸면 함께 바뀐다. 중복될 수 없다 */
	@Column(nullable = false, unique = true, length = 60)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private TierColor color;

	/** 가용 크기(MiB). 사용자가 실제로 쓸 수 있는 GPU 메모리다 */
	@Column(name = "usable_mib", nullable = false)
	private int usableMib;

	@Enumerated(EnumType.STRING)
	@Column(name = "compute_mode", nullable = false, length = 20)
	private ComputeMode computeMode;

	@Column(name = "disk_quota_gb", nullable = false)
	private int diskQuotaGb;

	/** 실행 시간 제한(시간). null이면 제한이 없다 */
	@Column(name = "run_time_limit_hours")
	private Integer runTimeLimitHours;

	/** 시간당 요율 */
	@Column(name = "credit_per_hour", nullable = false, precision = 8, scale = 2)
	private BigDecimal creditPerHour;

	/** 실습용 티어. 수강생에게는 이 티어만 표시된다 */
	@Column(nullable = false)
	private boolean practice;

	/** 생성 화면에 표시할지 */
	@Column(nullable = false)
	private boolean enabled;

	/** 인스턴스 티어. 이전 크기는 null이다 */
	@jakarta.persistence.ManyToOne(fetch = jakarta.persistence.FetchType.LAZY)
	@jakarta.persistence.JoinColumn(name = "grade_id")
	private GpuGrade grade;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private TierKind kind;

	/** 카드 수. SLICE는 1이다 */
	@Column(name = "card_count", nullable = false)
	private int cardCount;

	/** 메뉴의 VRAM(GiB): SLICE는 가용 크기, WHOLE은 카드 한 장에 적힌 메모리의 하한. 이전 크기는 null이다 */
	@Column(name = "vram_gib")
	private Integer vramGib;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public static Tier of(String name, TierColor color, int usableMib, ComputeMode computeMode, int diskQuotaGb,
			BigDecimal creditPerHour, boolean practice, boolean enabled) {
		Tier tier = new Tier();
		tier.name = name;
		tier.color = color;
		tier.usableMib = usableMib;
		tier.computeMode = computeMode;
		tier.diskQuotaGb = diskQuotaGb;
		tier.creditPerHour = creditPerHour;
		tier.practice = practice;
		tier.enabled = enabled;
		tier.kind = TierKind.SLICE;
		tier.cardCount = 1;
		return tier;
	}

	/** 티어의 VRAM 선택지. 이름과 요율은 티어에서 정한다 */
	public static Tier option(GpuGrade grade, TierKind kind, int vramGib, int cardCount, int diskQuotaGb,
			ComputeMode computeMode, boolean practice, boolean enabled) {
		Tier tier = of(nameOf(grade.getName(), vramGib, cardCount), colorOf(grade.getRank()), vramGib * 1024,
				computeMode, diskQuotaGb, priceOf(grade.getCreditPerGibHour(), vramGib, cardCount), practice, enabled);
		tier.grade = grade;
		tier.kind = kind;
		tier.vramGib = vramGib;
		tier.cardCount = kind == TierKind.SLICE ? 1 : cardCount;
		return tier;
	}

	/** 예: Entry 6 GB, Pro 2 × 48 GB */
	public static String nameOf(String gradeName, int vramGib, int cardCount) {
		return cardCount > 1 ? "%s %d × %d GB".formatted(gradeName, cardCount, vramGib)
				: "%s %d GB".formatted(gradeName, vramGib);
	}

	/** 티어 요율 × GiB × 카드 수(소수 둘째 자리) */
	public static BigDecimal priceOf(BigDecimal creditPerGibHour, int vramGib, int cardCount) {
		return creditPerGibHour.multiply(BigDecimal.valueOf((long) vramGib * cardCount))
				.setScale(2, java.math.RoundingMode.HALF_UP);
	}

	/** 화면의 색: 티어 순위에 따라 정한다 */
	static TierColor colorOf(int rank) {
		return switch (rank) {
			case 1 -> TierColor.GRAY;
			case 2 -> TierColor.GREEN;
			case 3 -> TierColor.BLUE;
			case 4 -> TierColor.ORANGE;
			default -> TierColor.BLACK;
		};
	}

	/** 티어의 이름이나 요율이 바뀌었을 때 이름과 요율을 다시 정한다 */
	public void followGrade() {
		if (grade == null || vramGib == null) {
			return;
		}
		this.name = nameOf(grade.getName(), vramGib, cardCount);
		this.creditPerHour = priceOf(grade.getCreditPerGibHour(), vramGib, cardCount);
		this.color = colorOf(grade.getRank());
	}

	public boolean isWhole() {
		return kind == TierKind.WHOLE;
	}

	public void rename(String name) {
		this.name = name;
	}

	public void changeColor(TierColor color) {
		this.color = color;
	}

	/** 크기를 바꾼다. 이 티어의 자리를 지정한 카드에 여전히 들어가는지 확인한 뒤에 호출한다(TierService) */
	public void resize(int usableMib) {
		this.usableMib = usableMib;
	}

	public void changeComputeMode(ComputeMode computeMode) {
		this.computeMode = computeMode;
	}

	public void changeDiskQuotaGb(int diskQuotaGb) {
		this.diskQuotaGb = diskQuotaGb;
	}

	/** 실행 시간 제한을 바꾼다. null이면 제한이 없다 */
	public void changeRunTimeLimitHours(Integer runTimeLimitHours) {
		this.runTimeLimitHours = runTimeLimitHours;
	}

	public void changeCreditPerHour(BigDecimal creditPerHour) {
		this.creditPerHour = creditPerHour;
	}

	public void changePractice(boolean practice) {
		this.practice = practice;
	}

	public void changeEnabled(boolean enabled) {
		this.enabled = enabled;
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

	/** 티어가 grade인 카드에 둘 수 있는지 */
	public boolean allowsGrade(GpuGrade grade) {
		return this.grade != null && grade != null && this.grade.getId().equals(grade.getId());
	}
}
