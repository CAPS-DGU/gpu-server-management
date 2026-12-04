package CAPS.CAPS_GPU_Server_Manage.privilege.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.repository.CreditTransactionRepository;
import CAPS.CAPS_GPU_Server_Manage.privilege.domain.Privilege;
import CAPS.CAPS_GPU_Server_Manage.privilege.repository.PrivilegeRepository;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;

/**
 * 이번 주 혜택. 사용자가 속한 쓸 수 있는 혜택 중 가장 큰 주간 크레딧 하나가 이번 주의 양이고(여럿이면 합하지 않는다),
 * 이번 주(서울 월요일 0시부터)에 정산한 사용분 중 혜택에서 쓴 양을 빼면 남은 양이다. 매주 월요일에 처음 양으로 돌아간다.
 * 플랫폼의 크레딧 주기는 모두 주 단위(월요일 시작)로 맞춘다(TF장 정상원, 2026-12-03).
 */
@Service
@RequiredArgsConstructor
public class AllowanceService {

	private final PrivilegeRepository privilegeRepository;
	private final CreditTransactionRepository transactionRepository;

	/** weekly: 이번 주의 양, used: 정산한 사용분 중 혜택에서 쓴 양, remaining: 남은 양, resetsOn: 다시 채워지는 날 */
	public record Allowance(BigDecimal weekly, BigDecimal used, BigDecimal remaining, LocalDate resetsOn, List<String> privileges) {
	}

	@Transactional(readOnly = true)
	public Allowance of(Long userId, Instant now) {
		LocalDate today = LocalDate.ofInstant(now, UserService.SEOUL);
		LocalDate weekStart = weekStart(today);
		List<Privilege> active = privilegeRepository.findActiveOf(userId, today);
		BigDecimal weekly = active.isEmpty() ? BigDecimal.ZERO.setScale(2) : active.get(0).getWeeklyCredits();
		BigDecimal used = transactionRepository.sumAllowanceUsedSince(userId, weekStart.atStartOfDay(UserService.SEOUL).toInstant());
		BigDecimal remaining = weekly.subtract(used).max(BigDecimal.ZERO).setScale(2);
		return new Allowance(weekly, used, remaining, weekStart.plusWeeks(1), active.stream().map(Privilege::getName).toList());
	}

	/** 그 날이 속한 주의 시작(월요일). 크레딧 주기를 세는 곳은 모두 이 기준을 쓴다 */
	public static LocalDate weekStart(LocalDate day) {
		return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
	}
}
