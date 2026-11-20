package CAPS.CAPS_GPU_Server_Manage.tier.domain;

/**
 * 티어의 연산 제한. SHARE면 인스턴스가 놓인 자리의 연산 상한을 받고, UNLIMITED면 상한 없이 시작한다.
 * 어느 쪽이든 그 자리는 카드의 연산 상한 계산에 들어간다.
 */
public enum ComputeMode {
	SHARE, UNLIMITED
}
