package CAPS.CAPS_GPU_Server_Manage.global.request;

/** 이름이나 주소처럼 사람이 적는 짧은 글에 거는 형식 규칙. 요청 DTO의 @Pattern에 쓴다. */
public final class TextRules {

	/** 공백이 아닌 글자가 하나는 있어야 한다. 전각 공백 같은 유니코드 공백만 적은 값도 걸러진다 */
	public static final String NOT_BLANK = "(?U)(?s).*\\S.*";

	/** 줄바꿈 같은 제어 문자는 받지 않는다 */
	public static final String NO_CONTROL = "[^\\p{Cc}]*";

	/**
	 * 사람 이름. 글자(한글, 영문 등)나 숫자로 시작하고, 그 밖에는 빈칸과 . , ' · ( ) - 만 받는다. 앞뒤의 공백은 있어도 된다.
	 * 가입 신청에 누구나 적을 수 있는 값이 관리자 화면에 그대로 보인다. 화면이 값을 그대로 그려 넣더라도
	 * 태그나 스크립트가 되지 못하게, 꺾쇠와 큰따옴표 같은 기호를 처음부터 받지 않는다.
	 * 비어 있는 값은 여기서 걸지 않는다(비었는지는 따로 본다).
	 */
	public static final String PERSON_NAME = "(?U)\\s*(?:[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} .,'·()\\-]*)?\\s*";

	public static final String PERSON_NAME_MESSAGE = "이름은 글자나 숫자로 시작해야 하고, 그 밖에는 공백과 기호 . , ' · ( ) - 만 사용할 수 있습니다.";

	/** 주소처럼 한 덩어리로 적는 값. 공백(전각 공백 같은 유니코드 공백 포함)과 제어 문자를 받지 않는다 */
	public static final String NO_WHITESPACE = "(?U)[^\\s\\p{Cc}]*";

	private TextRules() {
	}
}
