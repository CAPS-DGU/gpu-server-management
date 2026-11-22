package CAPS.CAPS_GPU_Server_Manage.global.request;

/** 이름이나 주소처럼 사람이 입력하는 짧은 텍스트에 적용하는 형식 규칙. 요청 DTO의 @Pattern에 사용한다. */
public final class TextRules {

	/** 공백이 아닌 문자가 하나 이상 있어야 한다. 전각 공백 같은 유니코드 공백만 입력한 값도 거절한다 */
	public static final String NOT_BLANK = "(?U)(?s).*\\S.*";

	/** 줄바꿈 같은 제어 문자는 허용하지 않는다 */
	public static final String NO_CONTROL = "[^\\p{Cc}]*";

	/**
	 * 사람 이름. 글자(한글, 영문 등)나 숫자로 시작하고, 그 밖에는 스페이스(U+0020)와 . , ' · ( ) - 만 허용한다. 앞뒤 공백은 있어도 된다.
	 * 가입 신청 때 누구나 입력할 수 있는 값이 관리자 화면에 그대로 표시된다. 화면이 값을 그대로 삽입하더라도
	 * 태그나 스크립트로 해석되지 않도록, 꺾쇠와 큰따옴표 같은 기호를 처음부터 허용하지 않는다.
	 * 빈 값은 여기서 검사하지 않는다(빈 값인지는 따로 검사한다).
	 */
	public static final String PERSON_NAME = "(?U)\\s*(?:[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} .,'·()\\-]*)?\\s*";

	public static final String PERSON_NAME_MESSAGE = "이름은 글자나 숫자로 시작해야 하고, 그 밖에는 공백과 기호 . , ' · ( ) - 만 사용할 수 있습니다.";

	/** 주소처럼 공백 없이 이어서 입력하는 값. 공백(전각 공백 같은 유니코드 공백 포함)과 제어 문자를 허용하지 않는다 */
	public static final String NO_WHITESPACE = "(?U)[^\\s\\p{Cc}]*";

	private TextRules() {
	}
}
