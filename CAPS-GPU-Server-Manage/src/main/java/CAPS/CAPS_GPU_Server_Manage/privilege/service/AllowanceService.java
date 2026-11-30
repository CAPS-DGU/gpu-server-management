package CAPS.CAPS_GPU_Server_Manage.privilege.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.repository.CreditTransactionRepository;
import CAPS.CAPS_GPU_Server_Manage.privilege.domain.Privilege;
import CAPS.CAPS_GPU_Server_Manage.privilege.repository.PrivilegeRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;

/**
 * 이번 달 혜택. 사용자가 속한 쓸 수 있는 혜택 중 가장 큰 월 크레딧 하나가 이번 달의 양이고(여럿이면 합하지 않는다),
 * 이번 달(서울 1일부터)에 정산한 사용분 중 혜택에서 쓴 양을 빼면 남은 양이다. 매달 1일에 처음 양으로 돌아간다.
 */
@Service
@RequiredArgsConstructor
public class AllowanceService {

	private final PrivilegeRepository privilegeRepository;
	private final CreditTransactionRepository transactionRepository;

	/** monthly: 이번 달의 양, used: 정산한 사용분 중 혜택에서 쓴 양, remaining: 남은 양, resetsOn: 다시 채워지는 날 */
	public record Allowance(BigDecimal monthly, BigDecimal used, BigDecimal remaining, LocalDate resetsOn, List<String> privileges) {
	}

	@Transactional(readOnly = true)
	public Allowance of(Long userId, Instant now) {
		LocalDate today = LocalDate.ofInstant(now, UserService.SEOUL);
		LocalDate monthStart = today.withDayOfMonth(1);
		List<Privilege> active = privilegeRepository.findActiveOf(userId, today);
		BigDecimal monthly = active.isEmpty() ? BigDecimal.ZERO.setScale(2) : active.get(0).getMonthlyCredits();
		BigDecimal used = transactionRepository.sumAllowanceUsedSince(userId, monthStart.atStartOfDay(UserService.SEOUL).toInstant());
		BigDecimal remaining = monthly.subtract(used).max(BigDecimal.ZERO).setScale(2);
		return new Allowance(monthly, used, remaining, monthStart.plusMonths(1), active.stream().map(Privilege::getName).toList());
	}
}
