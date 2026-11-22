package CAPS.CAPS_GPU_Server_Manage.credit.domain;

/** 크레딧 원장의 항목 종류(ERD 3.12) */
public enum CreditType {

	/** 관리자의 부여. 금액은 양수다 */
	GRANT,
	/** 인스턴스가 끝날 때의 사용분 정산. 금액은 음수(또는 0)다 */
	USAGE,
	/** 관리자의 조정. 금액은 양수일 수도 음수일 수도 있고, 사유를 함께 기록한다 */
	ADJUST
}
