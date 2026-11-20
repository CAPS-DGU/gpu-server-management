package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditTransactionRow.InstanceRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

/**
 * 관리자 API의 크레딧 이력 한 줄(API 명세서 7.7). 누구의 잔액이 바뀌었는지와 누가 처리했는지가 함께 온다.
 * instance는 사용분(USAGE)에만 있고, createdBy는 관리자의 부여·조정에만 있다(시스템이 한 정산은 null).
 */
public record AdminCreditTransactionRow(Long id, CreditType type, BigDecimal amount, BigDecimal balanceAfter,
		UserRef user, InstanceRef instance, String memo, UserRef createdBy, Instant createdAt) {

	/** 이력에 들어가는 사용자의 짧은 표현 */
	public record UserRef(Long id, String studentNo, String name) {

		static UserRef from(User user) {
			return user == null ? null : new UserRef(user.getId(), user.getStudentNo(), user.getName());
		}
	}

	public static AdminCreditTransactionRow from(CreditTransaction transaction) {
		return new AdminCreditTransactionRow(transaction.getId(), transaction.getType(), transaction.getAmount(),
				transaction.getBalanceAfter(), UserRef.from(transaction.getUser()),
				InstanceRef.from(transaction.getInstance()), transaction.getMemo(),
				UserRef.from(transaction.getCreatedBy()), transaction.getCreatedAt());
	}
}
