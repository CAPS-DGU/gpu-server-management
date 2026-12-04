package CAPS.CAPS_GPU_Server_Manage.credit.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditType;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		내 크레딧 내역의 항목. `amount`는 부호가 있는 금액(부여는 양수, 사용분은 음수, 조정은 양수 또는 음수)이고 `balanceAfter`는 이 항목을 반영한 뒤의 정산된 잔액이다.
		`instance`는 사용분(`USAGE`)에만 있다. `allowanceAmount`는 사용분 중 그달의 혜택에서 나간 양(0 이하)이며, 사용분 전체는 `amount + allowanceAmount`다.
		연구실 크레딧에서 낸 사용분이면 `lab`이 그 연구실이고 `labAmount`가 나간 양(0 이하)이며, `amount`와 `allowanceAmount`는 0이다.""")
public record CreditTransactionRow(Long id, CreditType type, BigDecimal amount, BigDecimal balanceAfter,
		InstanceRef instance, String memo, Instant createdAt, BigDecimal allowanceAmount,
		CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef lab, BigDecimal labAmount) {

	/** 사용분이 발생한 인스턴스의 요약 정보 */
	public record InstanceRef(Long id, String sshUsername) {

		static InstanceRef from(Instance instance) {
			return instance == null ? null : new InstanceRef(instance.getId(), instance.getSshUsername());
		}
	}

	public static CreditTransactionRow from(CreditTransaction transaction) {
		return new CreditTransactionRow(transaction.getId(), transaction.getType(), transaction.getAmount(),
				transaction.getBalanceAfter(), InstanceRef.from(transaction.getInstance()), transaction.getMemo(),
				transaction.getCreatedAt(), transaction.getAllowanceAmount(),
				CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef.from(transaction.getLab()), transaction.getLabAmount());
	}
}
