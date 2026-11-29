package CAPS.CAPS_GPU_Server_Manage.user.dto;

import java.time.LocalDate;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * labId는 null로 보내면 "소속 없음"으로 바꾸라는 뜻이라, 보내지 않은 경우와 구분해야 한다.
 * 그래서 record가 아닌 클래스로 정의하고, labId 필드가 요청에 있었는지를 따로 기록해 둔다.
 */
@Schema(description = """
		사용자 수정 요청. 본문에 넣은 필드만 변경한다.
		`labId`를 `null`로 보내면 소속이 해제된다. `status`는 `ACTIVE` 또는 `DISABLED`만 지정할 수 있다.
		`accessUntil`은 이용 기간이 끝나는 날(서울 날짜, 그날까지)이며 `null`로 보내면 기간을 없앤다.""")
@Getter
@Setter
@NoArgsConstructor
public class UpdateUserRequest {

	/** ACTIVE 또는 DISABLED. 승인(PENDING → ACTIVE)은 승인 API로 한다 */
	private UserStatus status;

	private Role role;

	/** 이름. 앞뒤 공백은 제거하고 저장한다 */
	@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
	@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
	@Pattern(regexp = TextRules.PERSON_NAME, message = TextRules.PERSON_NAME_MESSAGE)
	private String name;

	/** 소속 연구실. null이면 소속 없음 */
	private Long labId;

	/** 요청으로 직접 설정할 수 없도록, getter와 setter를 만들지 않는다 */
	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean labIdGiven;

	/** 요청에 labId 필드가 있을 때만 호출된다. */
	public void setLabId(Long labId) {
		this.labId = labId;
		this.labIdGiven = true;
	}

	/** 소속을 바꾸려는 요청인지(labId 필드를 보냈는지) */
	public boolean changesLab() {
		return labIdGiven;
	}

	/** 이용 기간이 끝나는 날. null이면 끝이 없다 */
	@Setter(AccessLevel.NONE)
	private LocalDate accessUntil;

	@Getter(AccessLevel.NONE)
	@Setter(AccessLevel.NONE)
	private boolean accessUntilGiven;

	/** 요청에 accessUntil 필드가 있을 때만 호출된다. */
	public void setAccessUntil(LocalDate accessUntil) {
		this.accessUntil = accessUntil;
		this.accessUntilGiven = true;
	}

	/** 이용 기간을 바꾸려는 요청인지 */
	public boolean changesAccessUntil() {
		return accessUntilGiven;
	}
}
