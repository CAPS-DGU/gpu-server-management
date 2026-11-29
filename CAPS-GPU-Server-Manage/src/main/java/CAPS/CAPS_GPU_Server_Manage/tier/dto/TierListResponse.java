package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		선택할 수 있는 티어 목록. `defaultTierId`는 화면에서 미리 선택해 둘 티어다. 수강생이면 빈 자리가 있는 첫 실습 티어(없으면 `null`), 다른 역할이면 `null`이다.""")
public record TierListResponse(Long defaultTierId, List<TierCard> tiers) {
}
