package CAPS.CAPS_GPU_Server_Manage.tier.service;

import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.node.service.NodeService;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierSeats;
import lombok.RequiredArgsConstructor;

/**
 * 사용자에게 표시되는 티어의 자리(ERD 5장 "티어의 빈 자리").
 * 온라인이고 운영 중(ACTIVE)인 장비마다 구한 티어의 자리를 합산한다. 그 밖의 장비(운영 전, 비우는 중, 보고가 끊긴 장비 등)의 자리는 세지 않는다.
 * 화면 안내용 값이다. 실제로 배치할 수 있는지는 Runner가 판정한다.
 */
@Service
@RequiredArgsConstructor
public class SeatService {

	private final NodeService nodeService;

	/** 한 티어의 전체 자리와 빈 자리 */
	public record Seats(int total, int available) {

		public static final Seats NONE = new Seats(0, 0);

		Seats plus(TierSeats node) {
			return new Seats(total + node.total(), available + node.available());
		}
	}

	/** 티어 id별 자리. 열려 있는 자리가 없는 티어는 결과에 포함되지 않는다(Seats.NONE으로 본다). */
	@Transactional(readOnly = true)
	public Map<Long, Seats> countByTier() {
		Map<Long, Seats> seats = new HashMap<>();
		for (TierSeats node : nodeService.findOpenSeats()) {
			seats.merge(node.tierId(), Seats.NONE.plus(node), (sum, ignored) -> sum.plus(node));
		}
		return seats;
	}
}
