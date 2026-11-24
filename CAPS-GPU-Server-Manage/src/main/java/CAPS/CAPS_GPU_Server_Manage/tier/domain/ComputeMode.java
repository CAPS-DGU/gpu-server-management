package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 티어의 연산 제한. SHARE면 인스턴스가 배치된 자리의 연산 상한을 적용받고, UNLIMITED면 상한 없이 시작한다.
 * 어느 쪽이든 이 티어의 자리는 카드의 연산 상한 계산에 포함된다.
 */
@Schema(enumAsRef = true, description = """
		티어의 연산 제한. `SHARE`이면 인스턴스가 배치된 자리의 연산 상한을 적용하고, `UNLIMITED`이면 적용하지 않는다.""")
public enum ComputeMode {
	SHARE, UNLIMITED
}
