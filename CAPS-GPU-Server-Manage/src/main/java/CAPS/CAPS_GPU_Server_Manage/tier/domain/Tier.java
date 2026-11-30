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
 * 티어. 사용자가 인스턴스를 만들 때 선택하는 상품이고 관리자가 원하는 대로 만든다.
 * 어느 그래픽카드에 자리를 몇 개 지정했는지는 GpuTier에 저장한다. 같은 티어는 어느 카드에 지정해도 가용 크기가 같다.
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

	/** 관리자가 붙인 상품명(예: v2.micro). 중복될 수 없고, 백엔드는 이름의 의미를 해석하지 않는다 */
	@Column(nullable = false, unique = true, length = 30)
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

	/** 시간당 요율 */
	@Column(name = "credit_per_hour", nullable = false, precision = 8, scale = 2)
	private BigDecimal creditPerHour;

	/** 실습용 티어. 수강생에게는 이 티어만 표시된다 */
	@Column(nullable = false)
	private boolean practice;

	/** 생성 화면에 표시할지 */
	@Column(nullable = false)
	private boolean enabled;

	/** 이 크기를 둘 수 있는 카드 등급. 비어 있으면 어느 카드에나 둘 수 있다 */
	@jakarta.persistence.ManyToMany
	@jakarta.persistence.JoinTable(name = "tier_grade", joinColumns = @jakarta.persistence.JoinColumn(name = "tier_id"),
			inverseJoinColumns = @jakarta.persistence.JoinColumn(name = "grade_id"))
	private java.util.Set<GpuGrade> grades = new java.util.LinkedHashSet<>();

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
		return tier;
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

	/** 등급이 grade인 카드에 둘 수 있는지. 등급을 정하지 않은 크기는 어디에나 둘 수 있다 */
	public boolean allowsGrade(GpuGrade grade) {
		return grades.isEmpty() || (grade != null && grades.stream().anyMatch(g -> g.getId().equals(grade.getId())));
	}

	public void changeGrades(java.util.Collection<GpuGrade> grades) {
		this.grades.clear();
		this.grades.addAll(grades);
	}
}
