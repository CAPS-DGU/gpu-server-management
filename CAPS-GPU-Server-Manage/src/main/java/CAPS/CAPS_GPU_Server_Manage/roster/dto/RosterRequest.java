package CAPS.CAPS_GPU_Server_Manage.roster.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = """
		가입 명단 만들기. 화면이 엑셀이나 CSV에서 읽은 행을 `entries`로 보낸다(파일은 보내지 않는다).
		`studentNo`는 영문 소문자와 숫자 4~20자이며 대문자는 소문자로 바꿔 저장한다. 같은 학번이 여러 번 있으면 처음 것만 쓴다.
		`name`이 있으면 가입할 때 이름도 맞아야 한다(공백과 대소문자 무시). `role`은 `STUDENT` 또는 `RESEARCHER`다.
		`validUntil`은 그날까지(서울 시간) 자동 승인에 쓰며, 없으면 기한이 없다. `startingCredits`는 승인할 때 주는 크레딧이다.
		`accessUntil`이 있으면 이 명단으로 승인한 계정의 이용 기간이 그날(서울 시간)까지가 된다(예: 수업 계정은 학기 끝).""")
public record RosterRequest(
		@NotBlank(message = "명단 이름을 입력해 주세요.") @Size(max = 100, message = "명단 이름은 100자까지 입력할 수 있습니다.") String name,
		@Size(max = 500, message = "메모는 500자까지 입력할 수 있습니다.") String note,
		@NotNull(message = "역할을 선택해 주세요.") Role role,
		Long labId,
		@DecimalMin(value = "0", message = "시작 크레딧은 0 이상이어야 합니다.")
		@DecimalMax(value = "1000000", message = "시작 크레딧은 1,000,000 이하여야 합니다.") BigDecimal startingCredits,
		LocalDate validUntil,
		LocalDate accessUntil,
		@NotEmpty(message = "명단에 한 사람 이상 있어야 합니다.")
		@Size(max = RosterRequest.MAX_ENTRIES, message = "명단 하나에 5,000명까지 넣을 수 있습니다.")
		List<@Valid @NotNull Entry> entries) {

	public static final int MAX_ENTRIES = 5000;

	public record Entry(@NotBlank(message = "학번이 빈 행이 있습니다.") String studentNo,
			@Size(max = 50, message = "이름은 50자까지입니다.") String name) {
	}
}
