package CAPS.CAPS_GPU_Server_Manage.global.request;

/** 이름처럼 사람이 적는 짧은 글에 거는 형식 규칙. 요청 DTO의 @Pattern에 쓴다. */
public final class TextRules {

	/** 공백이 아닌 글자가 하나는 있어야 한다. 전각 공백 같은 유니코드 공백만 적은 값도 걸러진다 */
	public static final String NOT_BLANK = "(?U)(?s).*\\S.*";

	/** 줄바꿈 같은 제어 문자는 받지 않는다 */
	public static final String NO_CONTROL = "[^\\p{Cc}]*";

	private TextRules() {
	}
}
