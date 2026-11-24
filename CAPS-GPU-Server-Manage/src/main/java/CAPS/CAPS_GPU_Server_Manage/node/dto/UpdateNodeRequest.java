package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 주소(host)는 수정할 수 없는 값이라 필드가 없다.
 * labId는 null로 보내면 "소유 없음"으로 바꾸라는 뜻이라, 보내지 않은 경우와 구분해야 한다.
 * 그래서 record가 아닌 클래스로 정의하고, labId 필드가 요청에 있었는지를 따로 기록해 둔다.
 */
@Schema(description = """
		장비 수정 요청. 본문에 넣은 필드만 변경한다.
		`labId`를 `null`로 보내면 소유 연구실이 해제된다. `maxInstances`는 장비의 동시 인스턴스 상한이다.""")
@Getter
@Setter
@NoArgsConstructor
public class UpdateNodeRequest {

	/** 이름. 앞뒤 공백은 제거하고 저장한다 */
	@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
	@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
	@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.")
	private String name;

	/** 소유 연구실. null이면 소유 없음 */
	private Long labId;

	/** 동시 인스턴스 상한 */
	@Min(value = 1, message = "동시 인스턴스 상한은 1 이상이어야 합니다.")
	private Integer maxInstances;

	/** 요청으로 직접 설정할 수 없도록, getter와 setter를 만들지 않는다 */
	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean labIdGiven;

	/** 요청에 labId 필드가 있을 때만 호출된다. */
	public void setLabId(Long labId) {
		this.labId = labId;
		this.labIdGiven = true;
	}

	/** 소유 연구실을 바꾸려는 요청인지(labId 필드를 보냈는지) */
	public boolean changesLab() {
		return labIdGiven;
	}
}
