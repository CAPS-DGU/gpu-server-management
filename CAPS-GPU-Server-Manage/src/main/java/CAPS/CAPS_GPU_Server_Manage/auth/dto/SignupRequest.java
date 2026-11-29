package CAPS.CAPS_GPU_Server_Manage.auth.dto;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import CAPS.CAPS_GPU_Server_Manage.user.domain.PasswordPolicy;
import CAPS.CAPS_GPU_Server_Manage.captcha.CaptchaService;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = """
		가입 신청 요청.

		- `studentNo`: 영문 소문자와 숫자 4~20자
		- `name`: 50자 이하. 글자나 숫자로 시작해야 하고, 그 밖에는 공백과 기호 `. , ' · ( ) -`만 사용할 수 있다. 앞뒤 공백은 제거하고 저장한다
		- `password`: 8~72자. 영문과 숫자를 모두 포함해야 하고, 공백과 한글은 사용할 수 없다
		- `consent`: 개인정보 수집·이용 안내에 동의했는지. `true`여야 가입할 수 있다(동의한 안내의 판을 계정에 남긴다)
		- `captcha`: 사람 확인의 답(`GET /api/v1/auth/captcha`). 서버 설정(app.captcha.signup)이 켜져 있으면 필요하다""")
public record SignupRequest(
		@NotNull(message = "학번을 입력해 주세요.")
		@Pattern(regexp = "^[a-z0-9]{4,20}$", message = "학번은 영소문자와 숫자만 사용해 4~20자로 입력해 주세요.") String studentNo,
		@NotNull(message = "이름을 입력해 주세요.")
		@Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "이름을 입력해 주세요.")
		@Pattern(regexp = TextRules.PERSON_NAME, message = TextRules.PERSON_NAME_MESSAGE) String name,
		@NotNull(message = "비밀번호를 입력해 주세요.")
		@Pattern(regexp = PasswordPolicy.REGEX, message = PasswordPolicy.MESSAGE) String password,
		@NotNull(message = "개인정보 수집·이용에 동의해 주세요.")
		@AssertTrue(message = "개인정보 수집·이용에 동의해 주세요.") Boolean consent,
		CaptchaService.Solution captcha) {
}
