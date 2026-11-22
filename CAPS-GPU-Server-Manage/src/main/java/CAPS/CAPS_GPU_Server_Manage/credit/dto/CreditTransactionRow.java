package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;

/** 내 크레딧 내역의 항목 하나(API 명세서 4.7). instance는 사용분(USAGE)에만 있다. */
public record CreditTransactionRow(Long id, CreditType type, BigDecimal amount, BigDecimal balanceAfter,
		InstanceRef instance, String memo, Instant createdAt) {

	/** 사용분이 발생한 인스턴스의 요약 정보 */
	public record InstanceRef(Long id, String sshUsername) {

		static InstanceRef from(Instance instance) {
			return instance == null ? null : new InstanceRef(instance.getId(), instance.getSshUsername());
		}
	}

	public static CreditTransactionRow from(CreditTransaction transaction) {
		return new CreditTransactionRow(transaction.getId(), transaction.getType(), transaction.getAmount(),
				transaction.getBalanceAfter(), InstanceRef.from(transaction.getInstance()), transaction.getMemo(),
				transaction.getCreatedAt());
	}
}
