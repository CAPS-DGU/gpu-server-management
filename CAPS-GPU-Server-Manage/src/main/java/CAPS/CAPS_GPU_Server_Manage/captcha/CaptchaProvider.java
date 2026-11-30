package CAPS.CAPS_GPU_Server_Manage.captcha;

/**
 * 사람 확인 방식. 지금은 자체 작업 증명(POW)과 끄기(OFF)뿐이다.
 * 외부 위젯 방식(예: Google reCAPTCHA)을 더할 때는 값을 하나 더하고, CaptchaService.verify에서 그 방식의 토큰을 확인하고,
 * 화면(packages/shared/src/captcha.ts)에서 위젯의 토큰을 같은 captcha 필드로 보내면 된다. 방법은 docs/operations.md의 사람 확인 절에 있다.
 */
public enum CaptchaProvider {
	/** 브라우저가 1초쯤 계산해 푸는 문제. 외부 서비스와 추적이 없다 */
	POW,
	/** 사람 확인을 하지 않는다 */
	OFF
}
