package CAPS.CAPS_GPU_Server_Manage.account.dto;

import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.account.domain.BatchOutcome;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		미리 보기(아무것도 바꾸지 않음). 줄마다 적용하면 어떻게 되는지와, 이미 있는 계정이면 지금 이름과 상태를 보인다.
		`counts`는 결과별 줄 수, `applicable`은 적용될 줄 수다.""")
public record BatchPreview(List<PreviewRow> rows, Map<BatchOutcome, Integer> counts, int applicable) {

	@Schema(name = "BatchPreviewRow")
	public record PreviewRow(Integer row, String studentNo, String name, BatchOutcome outcome, String currentName,
			UserStatus currentStatus) {
	}
}
