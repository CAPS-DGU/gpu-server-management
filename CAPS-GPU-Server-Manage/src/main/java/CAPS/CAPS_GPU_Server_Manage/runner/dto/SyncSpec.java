package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.Map;

/**
 * 동기화 응답 안의 인스턴스 사양(기획서 12장). image는 이미지의 참조, usableMib는 사용자에게 약속한 가용 크기다.
 * vramLimitMib(메모리 설정값)와 computeLimitPct(연산 상한)는 배치 보고 때 백엔드가 기록해 둔 값이고 배치 전에는 null이다.
 * Runner가 재시작해 컨테이너를 다시 만들 때는 두 값을 그대로 사용한다. computeLimitPct는 1 ~ 99일 때만 적용하고 null이나 100이면 적용하지 않는다.
 * env에는 주피터 토큰(JUPYTER_TOKEN)이 들어간다.
 */
public record SyncSpec(String sshUsername, SpecUser user, String image, Long tierId, int usableMib,
		Integer vramLimitMib, Integer computeLimitPct, int diskQuotaGb, Map<String, String> env) {

	/** 인스턴스 소유자의 신원. 소속이 없으면 labId는 null이다 */
	public record SpecUser(Long userId, String studentNo, Long labId) {
	}
}
