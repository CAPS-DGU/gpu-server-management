package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		장비에서 본 VRAM 선택지 하나. `used`는 이 장비에서 쓰고 있는 인스턴스 수, `available`은 지금 더 놓을 수 있는 수, `total`은 둘의 합이다.
		더 놓을 수 있는 수는 카드의 빈 메모리로 구하며, 선택지끼리 같은 메모리를 두고 계산하므로 선택지마다 따로 본 값이다.""")
public record NodeCapacity(Long tierId, String tierName, TierColor color, int total, int used, int available) {
}
