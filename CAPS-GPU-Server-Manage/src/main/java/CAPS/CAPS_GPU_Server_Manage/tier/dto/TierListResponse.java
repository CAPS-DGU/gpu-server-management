package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		생성 화면의 인스턴스 티어와 VRAM 선택지. `defaultTierId`는 화면에서 미리 고를 선택지다. 수강생이면 지금 만들 수 있는 첫 실습 선택지(없으면 `null`),
		다른 역할이면 `null`이다. `runTimeLimitHours`는 카드를 나눠 쓰는 선택지의 실행 시간 상한이며 꺼져 있으면 `null`이다.""")
public record TierListResponse(Long defaultTierId, Integer runTimeLimitHours, List<InstanceTierCard> tiers) {
}
