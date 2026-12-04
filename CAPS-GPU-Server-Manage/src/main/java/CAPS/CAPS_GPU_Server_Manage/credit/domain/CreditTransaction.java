package CAPS.CAPS_GPU_Server_Manage.credit.domain;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 크레딧 원장의 항목 하나. 잔액(users.credit_balance)을 바꿀 때마다 같은 트랜잭션에서 항목이 하나 생긴다.
 * 항목은 수정하거나 삭제하지 않는다. 한 사용자의 항목 금액을 모두 더하면 정산된 잔액과 같다.
 */
@Entity
@Table(name = "credit_transaction")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreditTransaction {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 잔액이 바뀐 사용자 */
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 20)
	private CreditType type;

	/** 부호가 있는 금액. 더한 금액은 양수, 차감한 금액은 음수다 */
	@Column(nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal amount;

	/** 이 항목을 기록한 직후의 정산된 잔액 */
	@Column(name = "balance_after", nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal balanceAfter;

	/** 사용분(USAGE)이 발생한 인스턴스. 부여와 조정에는 없다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "instance_id", updatable = false)
	private Instance instance;

	/** 사용분 중 이번 주 혜택에서 쓴 양(0 이하). amount는 계정 잔액이 바뀐 양이다(혜택에서 쓴 만큼은 잔액이 줄지 않음) */
	@Column(name = "allowance_amount", nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal allowanceAmount = BigDecimal.ZERO;

	/** 사유 */
	/** 사용분을 낸 연구실. 사용자 자신의 크레딧에서 냈으면 null */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "lab_id", updatable = false)
	private CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab;

	/** 사용분 중 연구실 크레딧에서 낸 양(음수 또는 0). 잔액(amount)과는 별개다 */
	@Column(name = "lab_amount", nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal labAmount = BigDecimal.ZERO;

	@Column(updatable = false, length = 200)
	private String memo;

	/** 처리한 관리자. 시스템이 정산한 항목에는 없다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "created_by", updatable = false)
	private User createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** 관리자의 부여(GRANT)나 조정(ADJUST) 항목 */
	public static CreditTransaction byAdmin(User user, CreditType type, BigDecimal amount, BigDecimal balanceAfter,
			String memo, User admin) {
		CreditTransaction transaction = new CreditTransaction();
		transaction.user = user;
		transaction.type = type;
		transaction.amount = amount;
		transaction.balanceAfter = balanceAfter;
		transaction.memo = memo;
		transaction.createdBy = admin;
		return transaction;
	}

	/**
	 * 인스턴스가 끝날 때의 사용분 정산 항목. amount는 잔액에서 뺀 양(음수 또는 0), allowanceAmount는 이번 주 혜택에서 쓴 양(음수 또는 0)이고
	 * 둘을 더하면 사용분 전체다.
	 */
	public static CreditTransaction usage(User user, Instance instance, BigDecimal amount, BigDecimal balanceAfter,
			BigDecimal allowanceAmount) {
		CreditTransaction transaction = new CreditTransaction();
		transaction.user = user;
		transaction.type = CreditType.USAGE;
		transaction.amount = amount;
		transaction.balanceAfter = balanceAfter;
		transaction.instance = instance;
		transaction.allowanceAmount = allowanceAmount;
		return transaction;
	}

	/** 연구실 크레딧에서 낸 사용분. 사용자의 잔액은 바뀌지 않으므로 amount는 0이고 balanceAfter는 지금의 잔액이다 */
	public static CreditTransaction labUsage(User user, Instance instance, CAPS.CAPS_GPU_Server_Manage.lab.domain.Lab lab,
			BigDecimal labAmount, BigDecimal balance) {
		CreditTransaction transaction = new CreditTransaction();
		transaction.user = user;
		transaction.type = CreditType.USAGE;
		transaction.amount = BigDecimal.ZERO.setScale(2);
		transaction.balanceAfter = balance;
		transaction.instance = instance;
		transaction.lab = lab;
		transaction.labAmount = labAmount;
		return transaction;
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
