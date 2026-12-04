package CAPS.CAPS_GPU_Server_Manage.credit.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.AdminCreditTransactionRow;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSummary;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditTransactionRow;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.GrantRequest;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.GrantResult;
import CAPS.CAPS_GPU_Server_Manage.credit.repository.CreditTransactionRepository;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import CAPS.CAPS_GPU_Server_Manage.privilege.service.AllowanceService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 크레딧: 내 잔액과 내역, 관리자의 부여와 조정, 관리자의 내역 조회, 인스턴스가 끝날 때의 사용분 정산, 생성 전의 잔액 확인.
 * 잔액(users.credit_balance)을 바꿀 때는 사용자의 행을 잠그고, 같은 트랜잭션에서 원장(credit_transaction)에 항목을 기록한다.
 * 그래서 한 사용자의 원장을 모두 더하면 항상 정산된 잔액과 같다. 실행 중에는 원장을 건드리지 않고 추정 잔액을 계산해 반환한다.
 * 잔액은 0 아래로 내려가지 않는다(정상원 결정, 2026-12-03): 조정은 잔액보다 많이 차감할 수 없고, 정산은 남은 잔액까지만 차감한다.
 * 크레딧 강제가 켜져 있으면 크레딧을 다 쓴 사용자의 인스턴스는 플랫폼이 중지한다(instance 도메인의 CreditStopJob).
 * 연구실이 내는 인스턴스(instance.paid_lab_id)는 사용자의 잔액과 혜택을 줄이지 않는다. 추정에서 빠지고, 정산은 연구실 크레딧에서 한다(LabCreditService).
 * 로그에는 사용자와 인스턴스의 id, 금액만 남기고 사유 내용은 남기지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreditService {

	/**
	 * 가입 크레딧의 사유. 관리자 콘솔이 가입을 승인하면서 주는 가입 크레딧과 같은 문자열이고,
	 * 사용자 콘솔은 사유가 이 값인 부여를 "가입 크레딧"으로 표시한다
	 */
	public static final String STARTING_MEMO = "Starting credits";

	/** 잔액 컬럼(NUMERIC(12,2))에 저장할 수 있는 최댓값 */
	private static final BigDecimal MAX_BALANCE = new BigDecimal("9999999999.99");

	private final CreditTransactionRepository creditTransactionRepository;
	private final UserService userService;
	private final AppProperties properties;
	private final Clock clock;
	private final OutageService outageService;
	private final AllowanceService allowanceService;
	private final LabCreditService labCreditService;

	/**
	 * 내 크레딧: 추정 잔액, 정산된 잔액, 감소 속도, 남은 시간. 과금 중인 인스턴스가 지금까지 사용한 크레딧을 빼서 계산한다.
	 * 크레딧 점검(event 도메인의 CreditLowJob)이 같은 식(CreditMath)으로 남은 시간이 1시간 미만인 사용자를 찾아 CREDIT_LOW를 남긴다
	 */
	@Transactional(readOnly = true)
	public CreditSummary summary(Long userId) {
		BigDecimal settled = userService.creditBalance(userId);
		Instant now = clock.instant();
		Estimate e = estimate(userId, settled, now);
		BigDecimal burnRate = CreditMath.burnRate(e.charging(), now, outageService::unbilledSeconds);
		AllowanceService.Allowance a = e.allowance();
		return new CreditSummary(e.balance(), settled, burnRate, CreditMath.hoursLeft(e.available(), burnRate),
				properties.credit().enforce(), a.weekly(), e.allowanceLeft(), a.resetsOn(), a.privileges());
	}

	/**
	 * 추정: 과금 중인 인스턴스의 지금까지 사용분이 먼저 이번 주 혜택에서, 모자라면 잔액에서 나간다고 보고 계산한다.
	 * available은 지금 더 쓸 수 있는 양(남은 혜택 + 잔액)이고 0 아래로 내려가지 않는다.
	 * 크레딧 부족 알림(CreditLowJob), 생성 확인, 다 쓴 사용자의 인스턴스 중지(CreditStopJob)가 같은 값을 쓴다.
	 */
	public record Estimate(List<Charging> charging, AllowanceService.Allowance allowance, BigDecimal balance,
			BigDecimal allowanceLeft, BigDecimal available) {
	}

	@Transactional(readOnly = true)
	public Estimate estimate(Long userId, BigDecimal settled, Instant now) {
		List<Charging> charging = creditTransactionRepository.findChargingByUserId(userId);
		BigDecimal accrued = CreditMath.accrued(charging, now, outageService::unbilledSeconds);
		AllowanceService.Allowance a = allowanceService.of(userId, now);
		BigDecimal fromAllowance = accrued.min(a.remaining());
		BigDecimal balance = CreditMath.estimatedBalance(settled, accrued.subtract(fromAllowance));
		BigDecimal allowanceLeft = a.remaining().subtract(fromAllowance).setScale(2);
		return new Estimate(charging, a, balance, allowanceLeft, balance.add(allowanceLeft));
	}

	/** 내 크레딧 내역. 최신순이다. */
	@Transactional(readOnly = true)
	public PageResponse<CreditTransactionRow> listMine(Long userId, Pageable pageable) {
		return PageResponse.from(
				creditTransactionRepository.findByUserId(userId, pageable).map(CreditTransactionRow::from));
	}

	/** 관리자의 크레딧 내역(부여, 조정, 사용분). 최신순이다. */
	@Transactional(readOnly = true)
	public PageResponse<AdminCreditTransactionRow> search(CreditSearchCondition condition, Pageable pageable) {
		return PageResponse.from(
				creditTransactionRepository.search(condition, pageable).map(AdminCreditTransactionRow::from));
	}

	/**
	 * 한 명 또는 여러 명에게 부여하거나 조정한다. 대상의 행을 id 순서로 모두 잠근 뒤 한 명씩 원장에 기록하고 잔액을 바꾼다.
	 * 한 명이라도 검증에 실패하면 아무에게도 적용하지 않는다(전부 롤백한다).
	 * 부여는 양수만, 조정은 0이 아니어야 하고 사유가 있어야 한다. 음수 조정으로 정산된 잔액이 0 아래로 내려가면 거절한다.
	 */
	@Transactional
	public GrantResult grant(Long adminId, GrantRequest request) {
		CreditType type = request.type();
		BigDecimal amount = request.amount().setScale(2);
		String memo = request.memo() == null || request.memo().isBlank() ? null : request.memo().strip();
		if (type == CreditType.USAGE) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "종류는 GRANT 또는 ADJUST여야 합니다.");
		}
		if (type == CreditType.ADJUST && memo == null) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "조정에는 사유를 입력해 주세요.");
		}
		if (amount.signum() == 0) {
			throw new ApiException(ErrorCode.INVALID_AMOUNT, "금액은 0일 수 없습니다.");
		}
		if (type == CreditType.GRANT && amount.signum() < 0) {
			throw new ApiException(ErrorCode.INVALID_AMOUNT, "부여 금액은 0보다 커야 합니다. 크레딧을 줄이려면 종류를 조정으로 선택해 주세요.");
		}

		// 같은 계정들을 수정하는 요청이 겹쳐도 데드락이 발생하지 않게, 잠그는 순서는 항상 id가 작은 쪽부터다
		List<User> users = userService.lockAll(request.userIds());
		for (User user : users) {
			if (user.isPending()) {
				// 승인 대기 계정은 크레딧 내역이 없어야 가입 신청을 항상 거절(삭제)할 수 있다
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "승인 대기 계정에는 크레딧을 부여하거나 조정할 수 없습니다. 먼저 승인해 주세요.");
			}
			BigDecimal after = user.getCreditBalance().add(amount);
			if (amount.signum() < 0 && after.signum() < 0) {
				throw new ApiException(ErrorCode.INVALID_AMOUNT, "잔액보다 많이 차감할 수 없습니다.");
			}
			if (after.compareTo(MAX_BALANCE) > 0) {
				throw new ApiException(ErrorCode.INVALID_AMOUNT, "적용 후 잔액이 허용되는 최대 잔액을 초과합니다. 금액을 줄여 주세요.");
			}
		}

		User admin = userService.reference(adminId);
		List<CreditTransaction> lines = new ArrayList<>();
		for (User user : users) {
			BigDecimal balanceAfter = userService.addCredit(user, amount);
			lines.add(CreditTransaction.byAdmin(user, type, amount, balanceAfter, memo, admin));
		}
		creditTransactionRepository.saveAll(lines);
		log.info("크레딧 {} count={} amount={} userIds={} adminId={}", type == CreditType.GRANT ? "부여" : "조정",
				users.size(), amount, users.stream().map(User::getId).toList(), adminId);
		return new GrantResult(users.size(), amount.multiply(BigDecimal.valueOf(users.size())));
	}

	/**
	 * 계정을 만들면서 함께 주는 가입 크레딧(명단 일괄 처리). 원장에는 부여로 남는다.
	 * created는 같은 트랜잭션에서 방금 저장한 계정이어서 다른 요청이 수정할 수 없으므로 잠그지 않는다. amount는 0보다 커야 한다.
	 */
	@Transactional
	public void grantStarting(User created, BigDecimal amount, User admin) {
		BigDecimal credits = amount.setScale(2);
		if (credits.signum() <= 0) {
			throw new IllegalArgumentException("가입 크레딧은 0보다 커야 한다");
		}
		BigDecimal balanceAfter = userService.addCredit(created, credits);
		creditTransactionRepository.save(CreditTransaction.byAdmin(created, CreditType.GRANT, credits, balanceAfter,
				STARTING_MEMO, admin));
		log.info("가입 크레딧 부여 userId={} amount={} adminId={}", created.getId(), credits, admin.getId());
	}

	/**
	 * 삭제하는 계정의 원장을 모두 지운다. 남은 잔액은 계정과 함께 사라진다.
	 * 이 계정의 인스턴스 기록을 지우기 전에 호출한다(사용분 항목이 인스턴스를 참조한다). 지운 항목의 수를 반환한다.
	 */
	@Transactional
	public int deleteLedgerOf(Long userId) {
		return creditTransactionRepository.deleteByUserId(userId);
	}

	/**
	 * 끝난 인스턴스의 사용분을 정산한다. 인스턴스가 끝나는 상태 전이(InstanceService.transit)와 같은 트랜잭션에서 호출된다.
	 * 사용분은 요율 × (끝난 시각 − 실행을 시작한 시각)이고, 사용분(USAGE) 항목을 기록하고 잔액을 그만큼 줄인다.
	 * 실행된 적이 없는 인스턴스(거절, 시작 실패, 실행 전의 종료)는 과금이 없어 아무것도 하지 않는다.
	 * 잔액에서는 남은 잔액까지만 차감한다. 잔액을 넘은 사용분은 차감하지 않고 로그에만 남긴다(uncharged).
	 * 크레딧을 다 쓴 시점부터 인스턴스가 실제로 멈출 때까지(점검 주기 1분과 종료에 걸리는 시간)의 사용분, 그리고 크레딧 강제가 꺼진 배포의 사용분이 여기에 해당한다.
	 * 원장에는 실제로 차감한 양을 기록하므로 원장의 합과 잔액은 계속 같다.
	 */
	@Transactional
	public void settle(Instance instance) {
		if (instance.getStartedAt() == null || instance.getEndedAt() == null) {
			return;
		}
		// 장비의 보고가 끊겨 서버를 쓸 수 없던 시간은 과금하지 않는다(정상원 결정, 2026-11-30)
		long unbilled = outageService.unbilledSeconds(instance.getGpu() == null ? null : instance.getGpu().getNode().getId(),
				instance.getStartedAt(), instance.getEndedAt());
		instance.recordUnbilledSeconds(unbilled);
		BigDecimal used = CreditMath.usage(instance.getCreditPerHour(), instance.getStartedAt(), instance.getEndedAt(), unbilled);
		// 같은 사용자의 부여나 조정, 다른 인스턴스의 정산과 겹쳐도 잔액 변경이 유실되지 않게, 사용자의 행을 잠그고 수정한다
		User user = userService.lock(instance.getUser().getId());
		if (instance.getPaidLab() != null) {
			settleByLab(instance, user, used);
			return;
		}
		// 이번 주 혜택에서 먼저 쓰고, 모자란 만큼 잔액에서 뺀다(혜택은 매주 월요일에 다시 채워진다)
		BigDecimal fromAllowance = used.min(allowanceService.of(user.getId(), clock.instant()).remaining());
		BigDecimal overAllowance = used.subtract(fromAllowance);
		// 잔액은 0 아래로 내려가지 않는다. 남은 잔액까지만 차감한다
		BigDecimal fromBalance = overAllowance.min(user.getCreditBalance());
		BigDecimal balanceAfter = userService.addCredit(user, fromBalance.negate());
		creditTransactionRepository.save(CreditTransaction.usage(user, instance, fromBalance.negate(), balanceAfter,
				fromAllowance.negate()));
		log.info("크레딧 정산 instanceId={} userId={} amount={} allowance={} uncharged={}", instance.getId(), user.getId(),
				fromBalance.negate(), fromAllowance.negate(), overAllowance.subtract(fromBalance));
	}

	/**
	 * 연구실이 내는 인스턴스의 정산. 연구실의 이번 주 남은 크레딧까지만 원장에 기록하고(lab_amount), 사용자의 잔액과 혜택은 바꾸지 않는다.
	 * 남은 양을 넘은 사용분(다 쓴 시점부터 실제로 멈출 때까지)은 기록하지 않고 로그에만 남긴다. 사용자의 잔액으로 넘기지 않는다.
	 * 같은 연구실의 다른 정산과 겹쳐도 남은 양을 넘겨 쓰지 않게 연구실의 행을 잠근다(잠그는 순서는 사용자, 연구실이다).
	 */
	private void settleByLab(Instance instance, User user, BigDecimal used) {
		CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab = labCreditService.lock(instance.getPaidLab().getId());
		BigDecimal fromLab = used.min(labCreditService.settledRemaining(lab, clock.instant()));
		creditTransactionRepository.save(CreditTransaction.labUsage(user, instance, lab, fromLab.negate(),
				user.getCreditBalance()));
		log.info("크레딧 정산(연구실) instanceId={} userId={} labId={} amount={} uncharged={}", instance.getId(),
				user.getId(), lab.getId(), fromLab.negate(), used.subtract(fromLab));
	}

	/**
	 * 새 인스턴스를 만들어도 되는 잔액인지 확인한다. 크레딧 강제가 켜져 있을 때만 확인하고, 남은 혜택과 추정 잔액의 합이 0이면 409 INSUFFICIENT_CREDIT 예외를 던진다.
	 * 인스턴스 생성에서 사용자 행을 잠근 뒤에 호출한다.
	 */
	@Transactional(readOnly = true)
	public void requireCredit(User user) {
		if (!properties.credit().enforce()) {
			return;
		}
		// 남은 혜택과 잔액을 합해 0 이하이면 거절한다
		if (estimate(user.getId(), user.getCreditBalance(), clock.instant()).available().signum() <= 0) {
			throw new ApiException(ErrorCode.INSUFFICIENT_CREDIT);
		}
	}
}
