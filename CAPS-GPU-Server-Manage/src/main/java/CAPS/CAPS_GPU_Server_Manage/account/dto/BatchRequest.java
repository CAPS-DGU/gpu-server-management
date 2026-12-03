package CAPS.CAPS_GPU_Server_Manage.account.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.account.domain.BatchOperation;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = """
		명단 일괄 처리. 화면이 엑셀이나 CSV에서 읽은 줄을 `rows`로 보낸다(파일은 보내지 않는다).
		`label`은 무엇 때문인지를 적는 이름이다(예: 2027 신입생, 2026 전기 졸업, 2027-1 휴학). 기록에 남는다.
		`CREATE`(계정 만들기)는 `role`(기본 `STUDENT`)과 초기 비밀번호가 필요하다: `sharedPassword`가 있으면 모두 같게, 없으면 줄마다 `password`.
		초기 비밀번호는 첫 로그인에서 바꿔야 하고 14일 안에 쓰지 않으면 관리자가 다시 정해야 한다. 비밀번호는 기록에 남지 않는다.
		`CREATE`의 줄에는 `credits`(가입 크레딧, 선택)를 줄 수 있다. 파일의 칸에 적힌 그대로 보내고, 비어 있거나 0이면 크레딧 없이 만든다.
		0 이상 1,000,000 이하의 숫자(소수 둘째 자리까지)가 아니면 그 줄은 `INVALID_CREDITS`로 건너뛴다. 준 크레딧은 계정의 크레딧 내역에 부여로 남는다.
		`PRIVILEGE`(혜택 주기)는 `privilegeId`가 필요하다(관리자의 혜택 화면에서 먼저 만든다).
		`row`는 파일의 줄 번호(메시지에 씀)이며 생략할 수 있다. 계정 만들기는 한 번에 1,000줄, 그 밖에는 5,000줄까지다.""")
public record BatchRequest(
		@NotNull(message = "무엇을 할지 골라 주세요.") BatchOperation operation,
		@NotBlank(message = "이름(사유)을 입력해 주세요.") @Size(max = 100, message = "이름은 100자까지 입력할 수 있습니다.") String label,
		@Size(max = 200, message = "파일 이름은 200자까지입니다.") String fileName,
		Role role,
		@Size(max = 72, message = "비밀번호는 72자까지 입력할 수 있습니다.") String sharedPassword,
		Long privilegeId,
		@NotEmpty(message = "명단에 한 줄 이상 있어야 합니다.")
		@Size(max = 5000, message = "한 번에 5,000줄까지 처리할 수 있습니다.") List<@Valid @NotNull Row> rows) {

	public static final int MAX_CREATE = 1000;

	@Schema(name = "BatchRow")
	public record Row(Integer row,
			@NotNull(message = "학번이 없는 줄이 있습니다.") @Size(max = 40, message = "학번이 너무 깁니다.") String studentNo,
			@Size(max = 100, message = "이름이 너무 깁니다.") String name,
			@Size(max = 100, message = "비밀번호가 너무 깁니다.") String password,
			@Size(max = 40, message = "가입 크레딧 값이 너무 깁니다.") String credits) {
	}
}
