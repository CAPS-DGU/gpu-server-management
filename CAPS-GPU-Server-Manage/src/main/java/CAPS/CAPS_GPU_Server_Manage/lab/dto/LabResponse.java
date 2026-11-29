package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 연구실 응답. `memberCount`는 소속 사용자 수, `nodeCount`는 소유한 장비 수, `creditBalanceTotal`은 구성원의 정산된 크레딧 잔액 합계다.""")
public record LabResponse(Long id, String name, long memberCount, long nodeCount, BigDecimal creditBalanceTotal) {

	/** 구성원이 없으면 합이 null로 조회된다. 크레딧은 항상 소수 둘째 자리까지 출력한다 */
	public LabResponse {
		creditBalanceTotal = (creditBalanceTotal == null ? BigDecimal.ZERO : creditBalanceTotal)
				.setScale(2, RoundingMode.HALF_UP);
	}

	/** 방금 만든 연구실. 구성원도 장비도 없다 */
	public static LabResponse created(Lab lab) {
		return new LabResponse(lab.getId(), lab.getName(), 0, 0, null);
	}
}
