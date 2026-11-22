package CAPS.CAPS_GPU_Server_Manage.image.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.image.domain.ImageKind;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * PATCH /admin/images/{imageId} 요청. 보낸 칸만 바꾼다.
 * libraries와 builtAt은 null로 보내면 비우라는 뜻이라, 보내지 않은 경우와 구분해야 한다.
 * 그래서 record가 아닌 클래스로 두고, 두 칸이 요청에 있었는지를 따로 적어 둔다.
 */
@Getter
@Setter
@NoArgsConstructor
public class UpdateImageRequest {

	/** 이름. 앞뒤의 공백은 떼고 저장한다 */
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

	/** 마지막으로 만든 때. null이면 비운다 */
	private Instant builtAt;

	/** true면 이 이미지를 기본으로 올린다. 기본 이미지에 false는 받지 않는다 */
	private Boolean isDefault;

	private Boolean enabled;

	/** 요청으로 직접 넣을 수 없게, 읽고 쓰는 메서드를 만들지 않는다 */
	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean librariesGiven;

	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean builtAtGiven;

	/** 요청에 libraries 칸이 있을 때만 불린다. */
	public void setLibraries(String libraries) {
		this.libraries = libraries;
		this.librariesGiven = true;
	}

	/** 요청에 builtAt 칸이 있을 때만 불린다. */
	public void setBuiltAt(Instant builtAt) {
		this.builtAt = builtAt;
		this.builtAtGiven = true;
	}

	/** 요청이 라이브러리 목록을 바꾸려 하는지(libraries 칸을 보냈는지) */
	public boolean changesLibraries() {
		return librariesGiven;
	}

	/** 요청이 만든 때를 바꾸려 하는지(builtAt 칸을 보냈는지) */
	public boolean changesBuiltAt() {
		return builtAtGiven;
	}
}
