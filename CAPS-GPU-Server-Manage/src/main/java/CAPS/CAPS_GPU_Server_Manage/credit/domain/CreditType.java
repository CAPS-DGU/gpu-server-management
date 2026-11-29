package CAPS.CAPS_GPU_Server_Manage.credit.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/** 크레딧 원장의 항목 종류 */
@Schema(enumAsRef = true, description = """
		크레딧 내역의 종류. `GRANT`는 관리자의 부여(양수), `USAGE`는 인스턴스가 끝날 때 정산하는 사용분(음수 또는 0), `ADJUST`는 관리자의 조정(양수 또는 음수)이다.""")
public enum CreditType {

	/** 관리자의 부여. 금액은 양수다 */
	GRANT,
	/** 인스턴스가 끝날 때의 사용분 정산. 금액은 음수(또는 0)다 */
	USAGE,
	/** 관리자의 조정. 금액은 양수일 수도 음수일 수도 있고, 사유를 함께 기록한다 */
	ADJUST
}
