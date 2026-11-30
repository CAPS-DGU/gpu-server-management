package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 그래픽카드 등급 API의 요청과 응답 */
public final class GpuGradeDtos {

	private GpuGradeDtos() {
	}

	@Schema(name = "GpuGradeRequest", description = """
			등급 만들기와 수정. `rank`는 높을수록 좋은 카드다(예: Standard 1, High 2, Workstation 3). 정렬과 "작은 크기가 높은 등급에 있음" 경고에 쓴다.""")
	public record GradeRequest(
			@NotBlank(message = "이름을 입력해 주세요.") @Size(max = 50, message = "이름은 50자까지 입력할 수 있습니다.") String name,
			@NotNull(message = "순위를 입력해 주세요.") @Min(value = 0, message = "순위는 0 이상입니다.") @Max(value = 100, message = "순위는 100 이하입니다.") Integer rank,
			@Size(max = 200, message = "메모는 200자까지 입력할 수 있습니다.") String note) {
	}

	@Schema(name = "GpuGradeResponse", description = "등급. `models`는 이 등급의 카드 모델, `sizes`는 이 등급에 둘 수 있는 크기의 이름이다.")
	public record GradeResponse(Long id, String name, int rank, String note, List<String> models, List<String> sizes) {
	}

	@Schema(name = "GpuModelRow", description = "카드 모델. `grade`가 `null`이면 등급을 정하지 않은 모델이다(등급을 정한 크기는 이 모델의 카드에 둘 수 없다). `cards`는 등록된 카드 수다.")
	public record ModelRow(Long id, String name, int vramMib, int lossMib, int marginMib, GpuModelRef.GradeRef grade, long cards) {
	}

	@Schema(name = "GpuModelGradeRequest", description = "카드 모델의 등급. `gradeId`가 `null`이면 등급을 없앤다.")
	public record ModelGradeRequest(Long gradeId) {
	}
}
