package CAPS.CAPS_GPU_Server_Manage.account.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 명단 한 줄의 결과. 미리 보기에서는 "적용하면 이렇게 된다", 기록에서는 "이렇게 했다"이다 */
@Schema(enumAsRef = true, description = """
		명단 한 줄의 결과. 앞의 넷은 적용(된) 결과이고, 나머지는 건너뛴(건너뛸) 이유다.

		- `CREATED`, `MADE_DORMANT`, `ACTIVATED`, `PRIVILEGED`: 계정을 만듦, 휴면으로 바꿈, 활성화함, 혜택을 줌
		- `EXISTS`: 이미 있는 학번(만들지 않음)
		- `UNKNOWN`: 없는 학번
		- `NAME_MISMATCH`: 학번은 있지만 이름이 다름(파일이나 계정을 확인)
		- `ALREADY`: 이미 그 상태(이미 휴면, 이미 활성, 이미 혜택 대상)
		- `NOT_DORMANT`: 휴면이 아닌 계정(승인 대기나 관리자가 비활성화한 계정은 활성화하지 않음)
		- `NOT_ACTIVE`: 쓰고 있는 계정이 아님(승인 대기나 비활성 계정은 휴면으로 바꾸거나 혜택을 주지 않음)
		- `ADMIN`: 관리자 계정(일괄 처리로 바꾸지 않음)
		- `INVALID_STUDENT_NO`: 학번 형식이 아님(영소문자와 숫자 4~20자)
		- `MISSING_NAME`, `INVALID_NAME`: 이름이 없거나 쓸 수 없는 글자가 있음
		- `MISSING_PASSWORD`, `WEAK_PASSWORD`: 초기 비밀번호가 없거나 규칙(영문과 숫자를 포함한 8~72자)에 맞지 않음
		- `INVALID_CREDITS`: 가입 크레딧이 0 이상 1,000,000 이하의 숫자(소수 둘째 자리까지)가 아님
		- `DUPLICATE`: 파일 안에서 같은 학번이 앞에 이미 있음""")
public enum BatchOutcome {
	CREATED,
	MADE_DORMANT,
	ACTIVATED,
	PRIVILEGED,
	EXISTS,
	UNKNOWN,
	NAME_MISMATCH,
	ALREADY,
	NOT_DORMANT,
	NOT_ACTIVE,
	ADMIN,
	INVALID_STUDENT_NO,
	MISSING_NAME,
	INVALID_NAME,
	MISSING_PASSWORD,
	WEAK_PASSWORD,
	INVALID_CREDITS,
	DUPLICATE;

	public boolean applies() {
		return this == CREATED || this == MADE_DORMANT || this == ACTIVATED || this == PRIVILEGED;
	}
}
