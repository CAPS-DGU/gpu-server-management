package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;

/** GET /instances 의 scope 쿼리 파라미터. 값은 active, latest, all 중 하나이고 대소문자를 구분하지 않는다. 앞뒤 공백은 무시한다. */
public enum InstanceScope {

	/** 활성 인스턴스만 */
	ACTIVE,
	/** 활성 인스턴스 전부와, 접속 이름마다 가장 최근에 끝난 인스턴스 하나. 같은 접속 이름의 활성 인스턴스가 있으면 끝난 인스턴스는 뺀다 */
	LATEST,
	/** 끝난 인스턴스까지 전부 */
	ALL;

	/** 비워 두면 active로 처리한다. 세 값 중 하나가 아니면 400 예외를 던진다. */
	public static InstanceScope parse(String value) {
		if (value == null || value.isBlank()) {
			return ACTIVE;
		}
		for (InstanceScope scope : values()) {
			if (scope.name().equalsIgnoreCase(value.strip())) {
				return scope;
			}
		}
		throw new ApiException(ErrorCode.VALIDATION_FAILED, "scope는 active, latest, all 중 하나여야 합니다.");
	}
}
