package CAPS.CAPS_GPU_Server_Manage.account.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 명단 일괄 처리의 종류. 상황(졸업, 휴학, 수업, 연구과제)은 종류가 아니라 이름(label)으로 적는다 */
@Schema(enumAsRef = true, description = """
		명단 일괄 처리의 종류.

		- `CREATE`: 계정 만들기(예: 신입생). 초기 비밀번호는 행마다 또는 모두 같게
		- `DORMANT`: 휴면으로 바꾸기(졸업, 휴학, 졸업유예·수료 등)
		- `ACTIVATE`: 휴면 해제(복학 등)
		- `PRIVILEGE`: 혜택 주기(수업, 연구과제 등)""")
public enum BatchOperation {
	CREATE,
	DORMANT,
	ACTIVATE,
	PRIVILEGE
}
