package CAPS.CAPS_GPU_Server_Manage.credit.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.LabCharging;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.Payer;
import CAPS.CAPS_GPU_Server_Manage.credit.repository.CreditTransactionRepository;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab;
import CAPS.CAPS_GPU_Server_Manage.lab.repository.LabRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import CAPS.CAPS_GPU_Server_Manage.privilege.service.AllowanceService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;

/**
 * 연구실 크레딧(TF장 정상원, 2026-12-03 K). 연구실은 관리자가 정한 주 크레딧(lab.weekly_credits)을 구성원이 함께 쓴다.
 * 매주 월요일 0시(서울)에 다시 채워지고 이월하지 않는다. 개인의 주 혜택(AllowanceService)과 같은 주기다.
 * 이번 주에 쓴 양은 원장(credit_transaction.lab_amount)에 정산된 사용분과, 연구실이 내는 과금 중인 인스턴스의 지금까지 사용분의 합이다.
 * 책임자가 구성원에게 주간 한도(users.lab_weekly_limit)를 정했으면 그 구성원은 한도까지만 쓴다.
 * 인스턴스를 만들 때 누가 낼지 정하고(instance.paid_lab_id) 실행 중에는 바뀌지 않는다. 연구실이 내는 인스턴스는 사용자의 잔액과 혜택을 줄이지 않고,
 * 연구실 크레딧이 모자라도 사용자의 잔액으로 넘어가지 않는다(다 쓰면 LabPayStopJob이 중지한다).
 */
@Service
@RequiredArgsConstructor
public class LabCreditService {

	private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

	private final CreditTransactionRepository creditTransactionRepository;
	private final LabRepository labRepository;
	private final OutageService outageService;
	private final AppProperties properties;

	/**
	 * 연구실의 이번 주 크레딧. weekly: 주 크레딧, used: 이번 주에 쓴 양(정산한 것과 과금 중인 것), remaining: 남은 양(0 이상),
	 * resetsOn: 다시 채워지는 날, burnRatePerHour: 연구실이 내는 과금 중인 인스턴스의 시간당 요율 합, hoursLeft: 남은 시간(요율 합이 0이면 null).
	 * usedByUser와 burnByUser는 구성원별로 나눈 값이다(이번 주에 쓴 적이 없고 과금 중인 것도 없는 구성원은 들어 있지 않다).
	 */
	public record Budget(BigDecimal weekly, BigDecimal used, BigDecimal remaining, LocalDate resetsOn,
			BigDecimal burnRatePerHour, BigDecimal hoursLeft, Map<Long, BigDecimal> usedByUser,
			Map<Long, BigDecimal> burnByUser) {

		/** 구성원이 이번 주에 연구실 크레딧에서 쓴 양 */
		public BigDecimal usedBy(Long userId) {
			return usedByUser.getOrDefault(userId, ZERO);
		}

		/** 주간 한도가 limit(null이면 제한 없음)인 구성원이 더 쓸 수 있는 양: 연구실에 남은 양과 한도에서 남은 양 중 작은 쪽 */
		public BigDecimal availableTo(Long userId, BigDecimal limit) {
			if (limit == null) {
				return remaining;
			}
			return remaining.min(limit.subtract(usedBy(userId)).max(ZERO)).setScale(2);
		}

		/** 주간 한도가 limit인 구성원이 지금 속도로 한도에 닿기까지 남은 시간. 한도가 없거나 과금 중인 것이 없으면 null */
		public BigDecimal hoursToLimit(Long userId, BigDecimal limit) {
			BigDecimal burn = burnByUser.get(userId);
			if (limit == null || burn == null) {
				return null;
			}
			return CreditMath.hoursLeft(limit.subtract(usedBy(userId)).max(ZERO), burn);
		}
	}

	@Transactional(readOnly = true)
	public Budget budget(Lab lab, Instant now) {
		Map<Long, BigDecimal> used = new HashMap<>();
		for (Object[] row : creditTransactionRepository.sumLabUsedByUserSince(lab.getId(), weekStart(now))) {
			used.put((Long) row[0], ((BigDecimal) row[1]).setScale(2));
		}
		Map<Long, List<Charging>> charging = new HashMap<>();
		for (LabCharging one : creditTransactionRepository.findChargingByLabId(lab.getId())) {
			charging.computeIfAbsent(one.userId(), id -> new java.util.ArrayList<>()).add(one.charging());
		}
		Map<Long, BigDecimal> burn = new HashMap<>();
		charging.forEach((userId, mine) -> {
			used.merge(userId, CreditMath.accrued(mine, now, outageService::unbilledSeconds), BigDecimal::add);
			burn.put(userId, CreditMath.burnRate(mine, now, outageService::unbilledSeconds));
		});
		BigDecimal total = used.values().stream().reduce(ZERO, BigDecimal::add);
		BigDecimal remaining = lab.getWeeklyCredits().subtract(total).max(ZERO).setScale(2);
		BigDecimal burnRate = burn.values().stream().reduce(ZERO, BigDecimal::add);
		LocalDate resetsOn = AllowanceService.weekStart(LocalDate.ofInstant(now, UserService.SEOUL)).plusWeeks(1);
		return new Budget(lab.getWeeklyCredits(), total, remaining, resetsOn, burnRate,
				CreditMath.hoursLeft(remaining, burnRate), used, burn);
	}

	/** 연구실이 이번 주에 쓴 양: 정산한 사용분과 과금 중인 인스턴스의 지금까지 사용분의 합 */
	@Transactional(readOnly = true)
	public BigDecimal used(Long labId, Instant now) {
		List<Charging> charging = creditTransactionRepository.findChargingByLabId(labId).stream()
				.map(LabCharging::charging).toList();
		return creditTransactionRepository.sumLabUsedSince(labId, weekStart(now))
				.add(CreditMath.accrued(charging, now, outageService::unbilledSeconds)).setScale(2);
	}

	/**
	 * 정산할 때 연구실 크레딧에서 낼 수 있는 양: 주 크레딧에서 이번 주에 이미 정산한 사용분만 뺀 값(0 이상)이다.
	 * 연구실의 행을 잠근 뒤에 호출한다(lock).
	 */
	@Transactional(readOnly = true)
	public BigDecimal settledRemaining(Lab lab, Instant now) {
		BigDecimal used = creditTransactionRepository.sumLabUsedSince(lab.getId(), weekStart(now));
		return lab.getWeeklyCredits().subtract(used).max(ZERO).setScale(2);
	}

	/** 연구실의 행을 잠그고 조회한다. 사용자의 행도 잠가야 하면 사용자를 먼저 잠근다 */
	@Transactional
	public Lab lock(Long labId) {
		return labRepository.findWithLockById(labId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "연구실을 찾을 수 없습니다."));
	}

	/**
	 * 새 인스턴스의 사용분을 낼 연구실. 사용자 자신의 크레딧에서 내면 null이다.
	 * wanted는 요청에서 고른 것, personalByDefault는 그 이름의 인스턴스 설정(연구실 크레딧을 쓸 수 있어도 자신이 낸다)이다.
	 * 고른 것이 없으면 설정대로 하고, 설정도 없으면 소속 연구실에 주 크레딧이 있을 때 연구실이 낸다.
	 * 연구실이 낼 차례인데 이번 주에 남은 것이 없으면(연구실의 크레딧이나 내 주간 한도) 409 LAB_CREDIT_UNAVAILABLE이다.
	 * 자신의 크레딧으로 조용히 넘기지 않는다: 모르는 사이에 잔액이 줄지 않게, 화면이 물어본 뒤 PERSONAL로 다시 요청한다.
	 * 크레딧 강제가 꺼진 배포에서는 남은 양을 확인하지 않는다.
	 */
	@Transactional(readOnly = true)
	public Lab payerFor(User user, Payer wanted, boolean personalByDefault, Instant now) {
		if (wanted == Payer.PERSONAL || (wanted == null && personalByDefault)) {
			return null;
		}
		Lab lab = user.getLab();
		if (lab == null || lab.getWeeklyCredits().signum() <= 0) {
			if (wanted == Payer.LAB) {
				throw new ApiException(ErrorCode.LAB_CREDIT_UNAVAILABLE,
						lab == null ? "소속 연구실이 없습니다." : "소속 연구실에 크레딧이 없습니다.");
			}
			return null;
		}
		if (!properties.credit().enforce()) {
			return lab;
		}
		Budget budget = budget(lab, now);
		if (budget.availableTo(user.getId(), user.getLabWeeklyLimit()).signum() > 0) {
			return lab;
		}
		throw new ApiException(ErrorCode.LAB_CREDIT_UNAVAILABLE, budget.remaining().signum() <= 0
				? "이번 주 연구실 크레딧을 모두 사용했습니다." : "이번 주에 연구실 크레딧에서 쓸 수 있는 한도를 모두 사용했습니다.");
	}

	/** 이번 주의 시작(월요일 0시, 서울) */
	public static Instant weekStart(Instant now) {
		return AllowanceService.weekStart(LocalDate.ofInstant(now, UserService.SEOUL)).atStartOfDay(UserService.SEOUL)
				.toInstant();
	}
}
