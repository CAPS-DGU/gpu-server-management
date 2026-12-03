package CAPS.CAPS_GPU_Server_Manage.account.dto;

import java.time.Instant;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.account.domain.AccountBatch;
import CAPS.CAPS_GPU_Server_Manage.account.domain.AccountBatchItem;
import CAPS.CAPS_GPU_Server_Manage.account.domain.BatchOperation;
import CAPS.CAPS_GPU_Server_Manage.account.domain.BatchOutcome;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "일괄 처리 기록. `items`는 기록 하나를 조회할 때만 있다(목록에서는 `null`). 항목의 `credits`는 그 줄에서 준 가입 크레딧이다(주지 않았으면 `null`).")
public record BatchResponse(Long id, BatchOperation operation, String label, String fileName, int total, int applied,
		String createdBy, Instant createdAt, Long privilegeId, List<Item> items) {

	@Schema(name = "BatchItem")
	public record Item(Integer row, String studentNo, String name, BatchOutcome outcome, Long userId,
			java.math.BigDecimal credits) {

		static Item of(AccountBatchItem item) {
			return new Item(item.getRowNo(), item.getStudentNo(), item.getName(), item.getOutcome(),
					item.getUser() == null ? null : item.getUser().getId(), item.getCredits());
		}
	}

	public static BatchResponse of(AccountBatch batch, boolean withItems) {
		return new BatchResponse(batch.getId(), batch.getOperation(), batch.getLabel(), batch.getFileName(), batch.getTotal(),
				batch.getApplied(), batch.getCreatedBy() == null ? null : batch.getCreatedBy().getName(), batch.getCreatedAt(),
				batch.getPrivilegeId(), withItems ? batch.getItems().stream().map(Item::of).toList() : null);
	}
}
