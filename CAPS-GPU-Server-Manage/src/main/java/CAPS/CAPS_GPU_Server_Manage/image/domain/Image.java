package CAPS.CAPS_GPU_Server_Manage.image.domain;

import java.time.Instant;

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

/** 컨테이너 이미지. 인스턴스를 만들 때 선택하는 실행 환경이다. 삭제하지 않고 비활성화한다(enabled). */
@Entity
@Table(name = "image")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Image {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 화면에 표시되는 이름 */
	@Column(nullable = false, length = 50)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ImageKind kind;

	/** 이미지 주소(레지스트리 경로 포함). 가능하면 digest로 고정한 값이다 */
	@Column(nullable = false, length = 255)
	private String reference;

	/** 라이브러리 목록. 화면에 표시만 하는 텍스트다 */
	@Column(columnDefinition = "text")
	private String libraries;

	/** 이미지를 마지막으로 빌드한 시각 */
	@Column(name = "built_at")
	private Instant builtAt;

	/** 생성 화면의 기본 선택. 기본 이미지는 하나뿐이다(DB의 유니크 인덱스 uq_image_default) */
	@Column(name = "is_default", nullable = false)
	private boolean defaultImage;

	@Column(nullable = false)
	private boolean enabled;

	/** 배포판을 묶는 값(UBUNTU, DEBIAN, RHEL …). 생성 화면에서 배포판 타일을 나누는 데 쓴다 */
	@Column(name = "os_family", nullable = false, length = 20)
	private String osFamily;

	/** 배포판 표시 이름(예: Ubuntu 24.04) */
	@Column(name = "os_name", nullable = false, length = 40)
	private String osName;

	/** 기본 패키지(Python, PyTorch, JupyterLab)가 들어 있는지. 없으면 브라우저 도구도 없다 */
	@Column(name = "with_packages", nullable = false)
	private boolean withPackages;

	/** 이 이미지 대신 보정 결과를 쓸 이미지. null이면 자기 보정 결과를 쓴다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "calibration_image_id")
	private Image calibrationImage;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	public static Image of(String name, ImageKind kind, String reference, String libraries, Instant builtAt,
			boolean defaultImage, boolean enabled) {
		Image image = new Image();
		image.name = name;
		image.kind = kind;
		image.reference = reference;
		image.libraries = libraries;
		image.builtAt = builtAt;
		image.defaultImage = defaultImage;
		image.enabled = enabled;
		image.osFamily = "UBUNTU";
		image.osName = "Ubuntu 24.04";
		image.withPackages = true;
		return image;
	}

	/** 배포판과 기본 패키지 포함 여부를 정한다. */
	public void describe(String osFamily, String osName, boolean withPackages) {
		this.osFamily = osFamily;
		this.osName = osName;
		this.withPackages = withPackages;
	}

	/** 보정 결과를 대신 쓸 이미지를 정한다(null이면 자기 것). */
	public void calibrateAs(Image calibrationImage) {
		this.calibrationImage = calibrationImage;
	}

	/** Runner가 배치와 메모리 계산에 쓸 보정 결과의 이미지 주소. 자기 것을 쓰면 null이다 */
	public String calibrationReference() {
		return calibrationImage == null ? null : calibrationImage.getReference();
	}

	public void rename(String name) {
		this.name = name;
	}

	public void changeKind(ImageKind kind) {
		this.kind = kind;
	}

	public void changeReference(String reference) {
		this.reference = reference;
	}

	public void changeLibraries(String libraries) {
		this.libraries = libraries;
	}

	public void changeBuiltAt(Instant builtAt) {
		this.builtAt = builtAt;
	}

	public void changeEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	/** 기본 이미지로 지정한다. 다른 이미지의 기본 지정을 먼저 해제한 뒤에 호출한다(ImageService). 해제는 엔티티가 아니라 일괄 수정 쿼리로 한다(ImageRepositoryCustom.clearDefault) */
	public void markDefault() {
		this.defaultImage = true;
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
