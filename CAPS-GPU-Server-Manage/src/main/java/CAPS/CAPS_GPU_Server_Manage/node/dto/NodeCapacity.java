package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierSeats;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		장비에 있는 한 티어의 자리. `total`은 지정한 자리 수(장비의 동시 인스턴스 상한 이내), `used`는 사용 중인 수, `available`은 빈 자리 수다.""")
public record NodeCapacity(Long tierId, String tierName, TierColor color, int total, int used, int available) {

	public static NodeCapacity from(TierSeats seats) {
		return new NodeCapacity(seats.tierId(), seats.tierName(), seats.color(), seats.total(), seats.used(),
				seats.available());
	}
}
