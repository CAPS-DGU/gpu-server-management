package CAPS.CAPS_GPU_Server_Manage.captcha;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import CAPS.CAPS_GPU_Server_Manage.global.openapi.ApiTags;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = ApiTags.AUTH)
@RestController
@RequiredArgsConstructor
public class CaptchaController {

	private final CaptchaService captchaService;

	@Operation(operationId = "captchaChallenge", summary = "사람 확인 문제", description = """
			작업 증명 문제. 0 이상 `maxNumber` 미만의 수 n 중 SHA-256(`salt` + n)의 16진수가 `challenge`와 같은 n을 찾아,
			`{salt, number, expires, signature}`를 가입 신청(`captcha`)이나 로그인(`captcha`)에 넣는다. 답은 한 번만 쓸 수 있고 `expires`(초)까지 유효하다.""")
	@GetMapping("/api/v1/auth/captcha")
	public ResponseEntity<CaptchaService.Challenge> challenge() {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(captchaService.challenge());
	}
}
