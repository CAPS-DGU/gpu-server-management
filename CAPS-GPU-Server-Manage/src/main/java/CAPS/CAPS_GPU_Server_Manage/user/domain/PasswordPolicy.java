package CAPS.CAPS_GPU_Server_Manage.user.domain;

/** 비밀번호 규칙. 회원 가입과 비밀번호 변경이 함께 쓴다. */
public final class PasswordPolicy {

	/** 8~72자, 영문과 숫자를 모두 포함. BCrypt가 72바이트까지만 보므로 공백 없는 ASCII로 제한한다 */
	public static final String REGEX = "^(?=.*[A-Za-z])(?=.*\\d)[\\x21-\\x7E]{8,72}$";

	public static final String MESSAGE = "8자 이상의 영문·숫자·특수문자로, 영문과 숫자를 모두 포함해야 합니다.";

	private PasswordPolicy() {
	}
}
