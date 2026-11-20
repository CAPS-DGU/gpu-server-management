package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.util.List;

/** GET /tiers 응답. defaultTierId는 미리 선택할 티어다. 수강생이면 빈 자리가 있는 첫 실습 티어, 그 밖에는 null이다. */
public record TierListResponse(Long defaultTierId, List<TierCard> tiers) {
}
