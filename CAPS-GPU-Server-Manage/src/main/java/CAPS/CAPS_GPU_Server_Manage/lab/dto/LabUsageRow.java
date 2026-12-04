package CAPS.CAPS_GPU_Server_Manage.lab.dto;

import java.math.BigDecimal;
import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		연구실 크레딧의 사용 내역 한 건: 구성원의 인스턴스가 끝나 정산한 사용분이다. `amount`는 연구실 크레딧에서 나간 양(0 이하)이다.
		인스턴스 기록이 삭제됐으면 `instance`는 `null`이다.""")
public record LabUsageRow(Long id, MyLabResponse.Person member, InstanceRef instance, BigDecimal amount, Instant createdAt) {

	@Schema(name = "LabUsageInstanceRef")
	public record InstanceRef(Long id, String sshUsername) {
	}

	public static LabUsageRow from(CreditTransaction transaction) {
		return new LabUsageRow(transaction.getId(), MyLabResponse.Person.from(transaction.getUser()),
				transaction.getInstance() == null ? null
						: new InstanceRef(transaction.getInstance().getId(), transaction.getInstance().getSshUsername()),
				transaction.getLabAmount(), transaction.getCreatedAt());
	}
}
