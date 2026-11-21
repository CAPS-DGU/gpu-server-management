package CAPS.CAPS_GPU_Server_Manage.user.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * PATCH /admin/users/{userId} 요청. 보낸 칸만 바꾼다.
 * labId는 null로 보내면 "소속 없음"으로 바꾸라는 뜻이라, 보내지 않은 경우와 구분해야 한다.
 * 그래서 record가 아닌 클래스로 두고, labId 칸이 요청에 있었는지를 따로 적어 둔다.
 */
@Getter
@Setter
@NoArgsConstructor
public class UpdateUserRequest {

	/** ACTIVE 또는 DISABLED. 승인(PENDING → ACTIVE)은 승인 API로 한다 */
	private UserStatus status;

	private Role role;

	/** 이름. 앞뒤의 공백은 떼고 저장한다 */
	@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
	@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
	@Pattern(regexp = TextRules.PERSON_NAME, message = TextRules.PERSON_NAME_MESSAGE)
	private String name;

	/** 소속 연구실. null이면 소속 없음 */
	private Long labId;

	/** 요청으로 직접 넣을 수 없게, 읽고 쓰는 메서드를 만들지 않는다 */
	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean labIdGiven;

	/** 요청에 labId 칸이 있을 때만 불린다. */
	public void setLabId(Long labId) {
		this.labId = labId;
		this.labIdGiven = true;
	}

	/** 요청이 소속을 바꾸려 하는지(labId 칸을 보냈는지) */
	public boolean changesLab() {
		return labIdGiven;
	}
}
