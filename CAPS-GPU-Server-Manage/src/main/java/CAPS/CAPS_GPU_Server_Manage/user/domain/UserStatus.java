package CAPS.CAPS_GPU_Server_Manage.user.domain;

/** 계정 상태 */
public enum UserStatus {
	/** 가입을 신청하고 관리자의 승인을 기다리는 중. 로그인할 수 없다 */
	PENDING,
	/** 사용 중 */
	ACTIVE,
	/** 관리자가 비활성화한 계정. 로그인할 수 없다 */
	DISABLED
}
