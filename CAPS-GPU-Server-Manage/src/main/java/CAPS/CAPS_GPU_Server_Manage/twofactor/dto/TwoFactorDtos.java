package CAPS.CAPS_GPU_Server_Manage.twofactor.dto;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 2단계 로그인 요청과 응답 */
public final class TwoFactorDtos {

	private TwoFactorDtos() {
	}

	@Schema(name = "TwoFactorStatus", description = """
			내 2단계 로그인 상태. `required`는 이 계정에 2단계 로그인이 필수인지(관리자이고 서버 설정이 켜져 있을 때),
			`recoveryCodesLeft`는 쓰지 않은 복구 코드 수다.""")
	public record Status(boolean enabled, Instant enabledAt, boolean required, long recoveryCodesLeft) {
	}

	@Schema(name = "TwoFactorSetup", description = """
			설정 시작. 인증 앱에 `otpauthUri`(QR 코드로 보여 준다)나 `secret`(직접 입력)을 넣고, 앱이 보여 주는 6자리 코드로 `enable`을 호출한다.
			`secret`은 10분 동안만 유효하며 아직 저장되지 않는다.""")
	public record Setup(String secret, String otpauthUri) {
	}

	@Schema(name = "TwoFactorCode", description = "인증 앱의 6자리 코드")
	public record Code(@NotBlank(message = "코드를 입력해 주세요.") @Size(max = 20) String code) {
	}

	@Schema(name = "TwoFactorPassword", description = "본인 확인용 현재 비밀번호")
	public record Password(@NotBlank(message = "비밀번호를 입력해 주세요.") @Size(max = 72) String password) {
	}

	@Schema(name = "RecoveryCodes", description = "복구 코드. 이번 한 번만 보여 주며 서버에는 해시만 남는다. 각각 한 번씩 쓸 수 있다.")
	public record RecoveryCodes(List<String> codes) {
	}

	@Schema(name = "LoginSecondStep", description = """
			로그인 2단계. `challenge`는 로그인 응답의 `twoFactorChallenge`, `code`는 인증 앱의 6자리 코드나 복구 코드(`xxxx-xxxx`)다.""")
	public record SecondStep(@NotBlank @Size(max = 100) String challenge,
			@NotBlank(message = "코드를 입력해 주세요.") @Size(max = 20) String code) {
	}
}
