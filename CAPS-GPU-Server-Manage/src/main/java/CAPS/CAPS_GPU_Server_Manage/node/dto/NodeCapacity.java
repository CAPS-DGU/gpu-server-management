package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierSeats;

/** 장비에 있는 한 티어의 자리와 현재 사용 현황(API 명세서 7.2의 capacity) */
public record NodeCapacity(Long tierId, String tierName, TierColor color, int total, int used, int available) {

	public static NodeCapacity from(TierSeats seats) {
		return new NodeCapacity(seats.tierId(), seats.tierName(), seats.color(), seats.total(), seats.used(),
				seats.available());
	}
}
