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
 * 크레딧 원장의 한 줄. 잔액(users.credit_balance)을 바꾸는 일마다 한 줄이 같은 트랜잭션에서 생긴다.
 * 줄은 고치거나 지우지 않는다. 한 사용자의 줄을 모두 더하면 그 사용자의 정산된 잔액이다.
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

	/** 부호가 있는 금액. 더한 것은 양수, 뺀 것은 음수다 */
	@Column(nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal amount;

	/** 이 줄을 적은 직후의 정산된 잔액 */
	@Column(name = "balance_after", nullable = false, updatable = false, precision = 12, scale = 2)
	private BigDecimal balanceAfter;

	/** 사용분(USAGE)이 생긴 인스턴스. 부여와 조정에는 없다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "instance_id", updatable = false)
	private Instance instance;

	/** 사유 */
	@Column(updatable = false, length = 200)
	private String memo;

	/** 처리한 관리자. 시스템이 한 정산에는 없다 */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "created_by", updatable = false)
	private User createdBy;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** 관리자의 부여(GRANT)나 조정(ADJUST) 한 줄 */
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

	/** 인스턴스가 끝날 때의 사용분 정산 한 줄. amount는 사용분에 빼기 부호를 붙인 값이다 */
	public static CreditTransaction usage(User user, Instance instance, BigDecimal amount, BigDecimal balanceAfter) {
		CreditTransaction transaction = new CreditTransaction();
		transaction.user = user;
		transaction.type = CreditType.USAGE;
		transaction.amount = amount;
		transaction.balanceAfter = balanceAfter;
		transaction.instance = instance;
		return transaction;
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
