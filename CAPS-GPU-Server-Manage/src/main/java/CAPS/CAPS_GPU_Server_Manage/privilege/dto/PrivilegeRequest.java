package CAPS.CAPS_GPU_Server_Manage.privilege.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = """
		혜택 만들기와 수정. `name`은 무엇 때문인지(예: 2027-1 머신러닝 실습, ○○연구실 연구과제)이며 겹칠 수 없다.
		`weeklyCredits`는 매주 받는 크레딧(매주 월요일에 다시 채워지고 남은 양은 넘어가지 않음), `endsOn`은 마지막 날(서울 날짜, 그날까지)이며 없으면 삭제할 때까지다.
		`note`에는 누가 요청했는지 등을 적는다.""")
public record PrivilegeRequest(
		@NotBlank(message = "이름을 입력해 주세요.") @Size(max = 100, message = "이름은 100자까지 입력할 수 있습니다.") String name,
		@NotNull(message = "주간 크레딧을 입력해 주세요.")
		@DecimalMin(value = "0.01", message = "주간 크레딧은 0보다 커야 합니다.")
		@DecimalMax(value = "1000000", message = "주간 크레딧은 1,000,000 이하여야 합니다.") BigDecimal weeklyCredits,
		LocalDate endsOn,
		@Size(max = 500, message = "메모는 500자까지 입력할 수 있습니다.") String note) {
}
