package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * PATCH /admin/nodes/{nodeId} 요청. 보낸 칸만 바꾼다. 주소(host)는 받지 않는다.
 * labId는 null로 보내면 "소유 없음"으로 바꾸라는 뜻이라, 보내지 않은 경우와 구분해야 한다.
 * 그래서 record가 아닌 클래스로 두고, labId 칸이 요청에 있었는지를 따로 적어 둔다.
 */
@Getter
@Setter
@NoArgsConstructor
public class UpdateNodeRequest {

	/** 이름. 앞뒤의 공백은 떼고 저장한다 */
	@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
	@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
	@Pattern(regexp = TextRules.NO_CONTROL, message = "이름에 줄바꿈이나 탭 같은 제어 문자는 사용할 수 없습니다.")
	private String name;

	/** 소유 연구실. null이면 소유 없음 */
	private Long labId;

	/** 동시 인스턴스 상한 */
	@Min(value = 1, message = "동시 인스턴스 상한은 1 이상이어야 합니다.")
	private Integer maxInstances;

	/** 요청으로 직접 넣을 수 없게, 읽고 쓰는 메서드를 만들지 않는다 */
	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean labIdGiven;

	/** 요청에 labId 칸이 있을 때만 불린다. */
	public void setLabId(Long labId) {
		this.labId = labId;
		this.labIdGiven = true;
	}

	/** 요청이 소유 연구실을 바꾸려 하는지(labId 칸을 보냈는지) */
	public boolean changesLab() {
		return labIdGiven;
	}
}
