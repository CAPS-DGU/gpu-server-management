package CAPS.CAPS_GPU_Server_Manage.user.domain;

/** 비밀번호 규칙. 회원 가입과 비밀번호 변경이 함께 쓴다. */
public final class PasswordPolicy {

	/** 8~72자, 영문과 숫자를 모두 포함. BCrypt가 72바이트까지만 보므로 공백 없는 ASCII로 제한한다 */
	public static final String REGEX = "^(?=.*[A-Za-z])(?=.*\\d)[\\x21-\\x7E]{8,72}$";

	public static final String MESSAGE = "비밀번호는 영문, 숫자, 특수문자만 사용해 8~72자로 입력해 주세요. 영문과 숫자를 모두 포함해야 합니다.";

	private PasswordPolicy() {
	}
}
