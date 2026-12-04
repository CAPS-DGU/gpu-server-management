package CAPS.CAPS_GPU_Server_Manage.lab.domain;

/** 연구실 초대의 상태. 대기 중(PENDING)인 초대만 수락하거나 거절할 수 있다 */
public enum LabInvitationStatus {
	PENDING, ACCEPTED, DECLINED, CANCELED, EXPIRED
}
