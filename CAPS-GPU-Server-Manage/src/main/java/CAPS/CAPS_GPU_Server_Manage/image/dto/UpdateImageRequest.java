package CAPS.CAPS_GPU_Server_Manage.image.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * libraries와 builtAt은 null로 보내면 비우라는 뜻이라, 보내지 않은 경우와 구분해야 한다.
 * 그래서 record가 아닌 클래스로 정의하고, 두 필드가 요청에 있었는지를 따로 기록해 둔다.
 */
@Schema(description = """
		이미지 수정 요청. 본문에 넣은 필드만 변경한다.
		`libraries`와 `builtAt`을 `null`로 보내면 값이 삭제된다. `isDefault`를 `true`로 보내면 이 이미지가 기본 이미지가 된다.""")
@Getter
@Setter
@NoArgsConstructor
public class UpdateImageRequest {

	/** 이름. 앞뒤 공백은 제거하고 저장한다 */
	@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
	@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
	@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.")
	private String name;

	private ImageKind kind;

	@Size(min = 1, max = 255, message = "이미지 주소는 1~255자로 입력해 주세요.")
	@Pattern(regexp = TextRules.NO_WHITESPACE, message = "이미지 주소에는 공백을 사용할 수 없습니다.")
	private String reference;

	/** 라이브러리 목록. null이면 비운다 */
	@Size(max = 2000, message = "라이브러리 목록은 2,000자까지 입력할 수 있습니다.")
	private String libraries;

	/** 마지막으로 빌드한 시각. null이면 비운다 */
	private Instant builtAt;

	/** true면 이 이미지를 기본으로 지정한다. 기본 이미지에 false는 허용하지 않는다 */
	private Boolean isDefault;

	private Boolean enabled;

	/** 배포판 계열(UBUNTU, DEBIAN, RHEL …) */
	@Size(max = 20, message = "배포판 계열은 20자까지 입력할 수 있습니다.")
	@Pattern(regexp = "^[A-Z0-9_]+$", message = "배포판 계열은 영문 대문자, 숫자, 밑줄로 입력해 주세요.")
	private String osFamily;

	/** 배포판 이름(예: Ubuntu 24.04) */
	@Size(min = 1, max = 40, message = "배포판 이름은 1~40자로 입력해 주세요.")
	@Pattern(regexp = TextRules.NO_CONTROL, message = "배포판 이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.")
	private String osName;

	/** 기본 패키지 포함 여부 */
	private Boolean packages;

	/** 보정 결과를 대신 쓸 이미지. 0이면 자기 보정 결과를 쓰게 되돌린다 */
	private Long calibrationImageId;

	/** 요청으로 직접 설정할 수 없도록, getter와 setter를 만들지 않는다 */
	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean librariesGiven;

	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean builtAtGiven;

	/** 요청에 libraries 필드가 있을 때만 호출된다. */
	public void setLibraries(String libraries) {
		this.libraries = libraries;
		this.librariesGiven = true;
	}

	/** 요청에 builtAt 필드가 있을 때만 호출된다. */
	public void setBuiltAt(Instant builtAt) {
		this.builtAt = builtAt;
		this.builtAtGiven = true;
	}

	/** 라이브러리 목록을 바꾸려는 요청인지(libraries 필드를 보냈는지) */
	public boolean changesLibraries() {
		return librariesGiven;
	}

	/** 빌드 시각을 바꾸려는 요청인지(builtAt 필드를 보냈는지) */
	public boolean changesBuiltAt() {
		return builtAtGiven;
	}
}
