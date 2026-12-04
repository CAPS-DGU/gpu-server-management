package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		생성 화면의 인스턴스 티어(예: Entry). `description`은 관리자가 쓴 설명, `creditPerGibHour`는 GiB·시간당 요율이다.
		`state`는 선택지 중 가장 나은 상태다(`AVAILABLE` > `FULL` > `MAINTENANCE` > `UNAVAILABLE`). 제공하지 않는 티어는 `UNAVAILABLE`이다.
		`options`는 이 티어의 VRAM 선택지(VRAM, 카드 수 순서)다.""")
public record InstanceTierCard(Long id, String name, int rank, String description, BigDecimal creditPerGibHour,
		OptionState state, List<TierCard> options) {
}
