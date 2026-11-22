package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditTransactionRow.InstanceRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

/**
 * 관리자 API의 크레딧 내역 항목 하나(API 명세서 7.7). 잔액이 바뀐 사용자(user)와 처리한 관리자(createdBy)를 포함한다.
 * instance는 사용분(USAGE)에만 있고, createdBy는 관리자의 부여와 조정에만 있다(시스템이 정산한 항목은 null).
 */
public record AdminCreditTransactionRow(Long id, CreditType type, BigDecimal amount, BigDecimal balanceAfter,
		UserRef user, InstanceRef instance, String memo, UserRef createdBy, Instant createdAt) {

	/** 내역에 포함되는 사용자 요약 정보 */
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
