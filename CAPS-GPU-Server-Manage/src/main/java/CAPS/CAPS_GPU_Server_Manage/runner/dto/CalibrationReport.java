package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * POST /internal/runner/nodes/{nodeId}/calibration 요청(API 명세서 8.5). 장비의 측정(상수 산출) 결과다.
 * success가 false면 error에 이유가 오고 나머지는 없을 수 있다. 성공한 보고에 gpus가 있어야 하는지는 Service가 본다.
 * recommendedMaxInstances는 동시 인스턴스 상한의 권고값이다.
 */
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

	/**
	 * 측정한 카드 하나. index는 장비 안의 카드 번호, poolMib는 인스턴스에 나눠 줄 수 있는 양이다.
	 * lossMib(손실)와 overshootMib(초과분)는 그 카드 모델의 상수가 된다. uuid와 contextMib는 없어도 된다.
	 */
	public record CalibratedGpu(
			@NotNull(message = "index를 보내 주세요.") Integer index,
			String uuid,
			@NotNull(message = "model을 보내 주세요.")
			@Pattern(regexp = TextRules.NOT_BLANK, message = "model을 보내 주세요.") String model,
			@NotNull(message = "totalMib를 보내 주세요.") Integer totalMib,
			@NotNull(message = "poolMib를 보내 주세요.") Integer poolMib,
			Integer contextMib,
			@NotNull(message = "lossMib를 보내 주세요.") Integer lossMib,
			@NotNull(message = "overshootMib를 보내 주세요.") Integer overshootMib) {
	}
}
