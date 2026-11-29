package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

@Schema(description = """
		장비 측정 결과 보고. 측정은 카드마다 풀과 카드 모델의 값(손실, 초과분)을 구하는 일이다.
		`success`가 `false`이면 `error`에 이유를 담고 나머지는 생략할 수 있다. 성공한 보고에는 `gpus`가 있어야 한다.
		`recommendedMaxInstances`는 장비의 동시 인스턴스 상한의 권고값이다.""")
public record CalibrationReport(
		@NotNull(message = "success를 보내 주세요.") Boolean success,
		Integer durationSec,
		String driverVersion,
		Integer cpuCores,
		Integer ramMib,
		Integer diskGb,
		Integer recommendedMaxInstances,
		List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") @Valid CalibratedGpu> gpus,
		String error) {

	@Schema(description = """
			측정한 카드 하나. `index`는 장비 안의 카드 번호, `totalMib`는 카드의 전체 메모리, `poolMib`는 인스턴스에 나눠 줄 수 있는 양이다.
			`lossMib`(손실)는 카드 모델의 손실이 되고, `overshootMib`(초과분)는 카드 모델의 여유분을 정하는 데 사용한다. `uuid`와 `contextMib`는 생략할 수 있다.
			`marginMib`(여유분)를 보내면 그 값을 쓰고, 생략하면 백엔드가 Runner와 같은 식 `max(64, 32단위로 올린 (초과분 + 32))`로 계산한다.""")
	public record CalibratedGpu(
			@NotNull(message = "index를 보내 주세요.") Integer index,
			String uuid,
			@NotNull(message = "model을 보내 주세요.")
			@Pattern(regexp = TextRules.NOT_BLANK, message = "model을 보내 주세요.") String model,
			@NotNull(message = "totalMib를 보내 주세요.") Integer totalMib,
			@NotNull(message = "poolMib를 보내 주세요.") Integer poolMib,
			Integer contextMib,
			@NotNull(message = "lossMib를 보내 주세요.") Integer lossMib,
			@NotNull(message = "overshootMib를 보내 주세요.") Integer overshootMib,
			Integer marginMib) {
	}
}
