package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 연구실 응답. `memberCount`는 소속 사용자 수, `nodeCount`는 소유한 장비 수, `creditBalanceTotal`은 구성원의 정산된 크레딧 잔액 합이다.
		`weeklyCredits`는 연구실의 주 크레딧(구성원이 함께 쓰고 매주 월요일 0시에 다시 채워진다. 0이면 없음), `weeklyUsed`는 이번 주에 쓴 양(정산한 것과 실행 중인 것의 지금까지 사용분),
		`heads`는 책임자들이다.""")
public record LabResponse(Long id, String name, long memberCount, long nodeCount, BigDecimal creditBalanceTotal,
		BigDecimal weeklyCredits, BigDecimal weeklyUsed, List<MyLabResponse.Person> heads) {

	/** 구성원이 없으면 합이 null로 조회된다. 크레딧은 항상 소수 둘째 자리까지 출력한다 */
	public LabResponse {
		creditBalanceTotal = scaled(creditBalanceTotal);
		weeklyCredits = scaled(weeklyCredits);
		weeklyUsed = scaled(weeklyUsed);
		heads = heads == null ? List.of() : heads;
	}

	private static BigDecimal scaled(BigDecimal value) {
		return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
	}

	/** 방금 만든 연구실. 구성원도 장비도 크레딧도 없다 */
	public static LabResponse created(Lab lab) {
		return new LabResponse(lab.getId(), lab.getName(), 0, 0, null, null, null, null);
	}

	/** 이번 주에 쓴 양과 책임자를 채운다 */
	public LabResponse with(BigDecimal weeklyUsed, List<MyLabResponse.Person> heads) {
		return new LabResponse(id, name, memberCount, nodeCount, creditBalanceTotal, weeklyCredits, weeklyUsed, heads);
	}
}
