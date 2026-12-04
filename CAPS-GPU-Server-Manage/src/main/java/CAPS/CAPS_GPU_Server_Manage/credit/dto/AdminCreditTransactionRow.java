package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditTransactionRow.InstanceRef;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 크레딧 내역 항목. `amount`는 부호가 있는 금액이고 `balanceAfter`는 이 항목을 반영한 뒤의 정산된 잔액이다.
		`user`는 잔액이 바뀐 사용자, `createdBy`는 부여하거나 조정한 관리자다.
		`instance`는 사용분(`USAGE`)에만 있고, `createdBy`는 사용분에서는 `null`이다.
		연구실 크레딧에서 낸 사용분이면 `lab`이 그 연구실이고 `labAmount`가 나간 양(0 이하)이며 `amount`는 0이다.""")
public record AdminCreditTransactionRow(Long id, CreditType type, BigDecimal amount, BigDecimal balanceAfter,
		UserRef user, InstanceRef instance, String memo, UserRef createdBy, Instant createdAt,
		CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef lab, BigDecimal labAmount) {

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
				UserRef.from(transaction.getCreatedBy()), transaction.getCreatedAt(),
				CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef.from(transaction.getLab()), transaction.getLabAmount());
	}
}
